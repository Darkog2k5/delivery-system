import { Injectable, Logger, OnModuleInit } from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { Repository } from 'typeorm';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { DispatchSettingEntity } from '../entities/dispatch-setting.entity';
import { HubEntity } from '../entities/hub.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { MAX_POINTS, roadDistanceLookup } from '../common/road-routing';
import { DEFAULT_MAX_ACTIVE_ORDERS, PlannedAssignment, planAutoAssignments, pointKey, roadPointGroups } from '../domain/auto-assign';
import { WAYBILL_STATUS } from '../domain/waybill-state-machine';
import { DispatchService } from './dispatch.service';

const KEY_ENABLED = 'auto_assign.enabled';
const KEY_MAX_ACTIVE = 'auto_assign.max_active_orders';
export const AUTO_DISPATCH_ACTOR = 'AUTO_DISPATCH';

export interface AutoAssignScope {
  hubCode?: string;
  trackingCodes?: string[];
}

export interface AutoAssignSettings {
  enabled: boolean;
  maxActiveOrders: number;
  updatedBy: string | null;
  updatedAt: Date | null;
}

/**
 * UC26 (mở rộng): Admin xem gợi ý và bấm "Tự động gán" cho các đơn CREATED.
 * Chế độ gán hoàn toàn tự động khi Shop tạo đơn là tùy chọn, MẶC ĐỊNH TẮT
 * để luồng gán thủ công của UC26 (kịch bản demo, TC-07) giữ nguyên.
 */
@Injectable()
export class AutoAssignService implements OnModuleInit {
  private readonly logger = new Logger(AutoAssignService.name);

  constructor(
    @InjectRepository(DispatchOrderEntity)
    private readonly orderRepo: Repository<DispatchOrderEntity>,
    @InjectRepository(ShipperEntity)
    private readonly shipperRepo: Repository<ShipperEntity>,
    @InjectRepository(HubEntity)
    private readonly hubRepo: Repository<HubEntity>,
    @InjectRepository(DispatchSettingEntity)
    private readonly settingRepo: Repository<DispatchSettingEntity>,
    private readonly dispatchService: DispatchService,
  ) {}

  onModuleInit() {
    this.dispatchService.setAfterOrderCreated(async (order) => {
      await this.handleNewOrder(order.trackingCode);
    });
  }

  async getSettings(): Promise<AutoAssignSettings> {
    const [enabled, maxActive] = await Promise.all([
      this.settingRepo.findOneBy({ settingKey: KEY_ENABLED }),
      this.settingRepo.findOneBy({ settingKey: KEY_MAX_ACTIVE }),
    ]);
    const max = Number(maxActive?.settingValue);
    return {
      enabled: enabled?.settingValue === 'true',
      maxActiveOrders: Number.isInteger(max) && max > 0 ? max : DEFAULT_MAX_ACTIVE_ORDERS,
      updatedBy: enabled?.updatedBy ?? maxActive?.updatedBy ?? null,
      updatedAt: enabled?.updatedAt ?? maxActive?.updatedAt ?? null,
    };
  }

  async updateSettings(input: { enabled?: boolean; maxActiveOrders?: number }, actorCode?: string) {
    const actor = actorCode || 'ADMIN';
    if (input.enabled !== undefined) {
      await this.settingRepo.save(this.settingRepo.create({
        settingKey: KEY_ENABLED, settingValue: String(input.enabled), updatedBy: actor,
      }));
    }
    if (input.maxActiveOrders !== undefined) {
      await this.settingRepo.save(this.settingRepo.create({
        settingKey: KEY_MAX_ACTIVE, settingValue: String(input.maxActiveOrders), updatedBy: actor,
      }));
    }
    const settings = await this.getSettings();
    // Vừa bật chế độ tự động: gán luôn các đơn đang chờ để không bị sót.
    const assignedNow = input.enabled === true ? (await this.run({}, actor)).assigned : 0;
    return { ...settings, assignedNow };
  }

  /** Xem trước kết quả gán, không thay đổi dữ liệu. */
  async preview(scope: AutoAssignScope = {}) {
    const { items, settings } = await this.plan(scope);
    return summarize(items, settings.maxActiveOrders);
  }

  /** Thực hiện gán theo kế hoạch; mỗi đơn gán độc lập, lỗi đơn này không chặn đơn khác. */
  async run(scope: AutoAssignScope = {}, actorCode?: string) {
    const { items, settings } = await this.plan(scope);
    const results: (PlannedAssignment & { assigned: boolean; error?: string })[] = [];
    for (const item of items) {
      if (!item.shipperCode) {
        results.push({ ...item, assigned: false });
        continue;
      }
      try {
        await this.dispatchService.assignShipper(
          { trackingCode: item.trackingCode, shipperCode: item.shipperCode },
          actorCode || AUTO_DISPATCH_ACTOR,
          `Hệ thống tự động điều phối tài xế ${item.shipperName} (${item.shipperCode}) đến lấy hàng`,
        );
        results.push({ ...item, assigned: true });
      } catch (err: any) {
        const message = err?.response?.message || err?.message || 'Lỗi không xác định';
        results.push({ ...item, assigned: false, error: String(message) });
      }
    }
    const summary = summarize(results, settings.maxActiveOrders);
    return { ...summary, assigned: results.filter((r) => r.assigned).length, items: results };
  }

  /** Gọi sau khi Miền 2 nhận đơn mới từ Miền 1 (RabbitMQ hoặc HTTP dự phòng). */
  async handleNewOrder(trackingCode: string) {
    try {
      const settings = await this.getSettings();
      if (!settings.enabled) return;
      const result = await this.run({ trackingCodes: [trackingCode] }, AUTO_DISPATCH_ACTOR);
      const item = result.items[0];
      if (item && !item.assigned) {
        this.logger.warn(`Tự động gán ${trackingCode} chưa thành công: ${item.error || item.reason}`);
      }
    } catch (err: any) {
      // Không để lỗi tự động gán làm hỏng việc nhận đơn; đơn vẫn ở CREATED cho Admin gán tay.
      this.logger.error(`Tự động gán ${trackingCode} lỗi: ${err?.message || err}`);
    }
  }

  private async plan(scope: AutoAssignScope) {
    const settings = await this.getSettings();
    const codes = (scope.trackingCodes || []).map((c) => c.trim()).filter(Boolean);
    const hubCode = scope.hubCode && scope.hubCode !== 'ALL' ? scope.hubCode.trim() : undefined;
    const [orders, shippers, hubs] = await Promise.all([
      this.orderRepo.find({ where: { orderStatus: WAYBILL_STATUS.CREATED }, order: { createdAt: 'ASC' } }),
      this.shipperRepo.find(),
      this.hubRepo.find(),
    ]);
    const candidates = orders.filter((o) =>
      (!hubCode || o.hubCode === hubCode) && (codes.length === 0 || codes.includes(o.trackingCode)));
    const now = new Date();
    const roadKm = await roadDistanceLookup(roadPointGroups(candidates, shippers, hubs, MAX_POINTS, now), pointKey);
    const items = planAutoAssignments(candidates, shippers, hubs, { maxActiveOrders: settings.maxActiveOrders, now, roadKm });
    return { items, settings };
  }
}

function summarize<T extends PlannedAssignment>(items: T[], maxActiveOrders: number) {
  return {
    totalOrders: items.length,
    assignable: items.filter((i) => i.shipperCode).length,
    unassignable: items.filter((i) => !i.shipperCode).length,
    maxActiveOrders,
    items,
  };
}
