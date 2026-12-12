import {
  BadRequestException,
  ConflictException,
  Injectable,
  Logger,
  NotFoundException,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { Repository } from 'typeorm';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { HubEntity } from '../entities/hub.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { WAYBILL_STATUS } from '../domain/waybill-state-machine';
import {
  CreateHubDto,
  InternalShipperProfileDto,
  InternalShipperSyncDto,
  UpdateHubDto,
  UpdateShipperDto,
} from '../dto/dispatch.dto';
import { applyShipperProfile, ShipperProfileSyncResult } from './shipper-profile-sync';

/** Trạng thái đơn đã kết thúc (không còn chiếm dụng bưu cục / tài xế). */
const TERMINAL_STATUSES: string[] = [WAYBILL_STATUS.DELIVERED, WAYBILL_STATUS.CANCELLED];

/** UC25: Admin quản lý mạng lưới bưu cục (Hub) và hồ sơ tác nghiệp của tài xế. */
@Injectable()
export class HubService {
  private readonly logger = new Logger(HubService.name);

  constructor(
    @InjectRepository(HubEntity)
    private readonly hubRepo: Repository<HubEntity>,
    @InjectRepository(ShipperEntity)
    private readonly shipperRepo: Repository<ShipperEntity>,
    @InjectRepository(DispatchOrderEntity)
    private readonly orderRepo: Repository<DispatchOrderEntity>,
  ) {}

  /** Danh sách Hub kèm số tài xế, tài xế online và số đơn đang xử lý tại Hub. */
  async listHubsWithStats() {
    const [hubs, shippers, orders] = await Promise.all([
      this.hubRepo.find({ order: { hubCode: 'ASC' } }),
      this.shipperRepo.find(),
      this.orderRepo.find(),
    ]);
    return hubs.map((h) => {
      const hubShippers = shippers.filter((s) => s.hubCode === h.hubCode);
      return {
        ...h,
        shipperCount: hubShippers.length,
        onlineShippers: hubShippers.filter((s) => s.isOnline).length,
        activeOrders: orders.filter(
          (o) => o.hubCode === h.hubCode && !TERMINAL_STATUSES.includes(o.orderStatus),
        ).length,
      };
    });
  }

  async createHub(dto: CreateHubDto) {
    const hubCode = dto.hubCode.trim().toUpperCase();
    if (await this.hubRepo.findOneBy({ hubCode })) {
      throw new ConflictException({
        message: `Mã bưu cục ${hubCode} đã tồn tại`,
        errorCode: 'ERR_HUB_EXISTS',
        field: 'hubCode',
      });
    }
    const hub = this.hubRepo.create({
      hubCode,
      hubName: dto.hubName.trim(),
      district: dto.district.trim(),
      address: dto.address.trim(),
      lat: Number(dto.lat),
      lng: Number(dto.lng),
    });
    return this.hubRepo.save(hub);
  }

  async updateHub(hubCode: string, dto: UpdateHubDto) {
    const hub = await this.requireHub(hubCode);
    hub.hubName = dto.hubName.trim();
    hub.district = dto.district.trim();
    hub.address = dto.address.trim();
    hub.lat = Number(dto.lat);
    hub.lng = Number(dto.lng);
    return this.hubRepo.save(hub);
  }

  /** Chỉ xóa được Hub không còn tài xế trực thuộc và không còn đơn đang xử lý. */
  async deleteHub(hubCode: string) {
    const hub = await this.requireHub(hubCode);
    const shipperCount = await this.shipperRepo.count({ where: { hubCode: hub.hubCode } });
    const activeOrders = (await this.orderRepo.find({ where: { hubCode: hub.hubCode } })).filter(
      (o) => !TERMINAL_STATUSES.includes(o.orderStatus),
    ).length;
    if (shipperCount > 0 || activeOrders > 0) {
      throw new ConflictException({
        message: `Không thể xóa ${hub.hubCode}: còn ${shipperCount} tài xế trực thuộc và ${activeOrders} đơn đang xử lý. Hãy điều chuyển trước khi xóa.`,
        errorCode: 'ERR_HUB_IN_USE',
        data: { errorCode: 'ERR_HUB_IN_USE', shipperCount, activeOrders },
      });
    }
    await this.hubRepo.delete({ hubCode: hub.hubCode });
    return { deleted: true, hubCode: hub.hubCode };
  }

  /** Điều chuyển tài xế sang Hub khác / cập nhật biển số xe. */
  async updateShipper(shipperCode: string, dto: UpdateShipperDto) {
    const shipper = await this.shipperRepo.findOneBy({ shipperCode });
    if (!shipper) {
      throw new NotFoundException({
        message: `Không tìm thấy tài xế với mã ${shipperCode}`,
        errorCode: 'ERR_SHIPPER_NOT_FOUND',
      });
    }
    if (!dto.hubCode && !dto.vehiclePlate) {
      throw new BadRequestException({
        message: 'Không có thông tin nào cần cập nhật',
        errorCode: 'ERR_NOTHING_TO_UPDATE',
      });
    }
    if (dto.hubCode && dto.hubCode.trim().toUpperCase() !== shipper.hubCode) {
      const target = await this.requireHub(dto.hubCode);
      if (Number(shipper.activeOrdersCount || 0) > 0) {
        throw new ConflictException({
          message: `Tài xế ${shipperCode} đang giữ ${shipper.activeOrdersCount} đơn chưa hoàn tất, chưa thể điều chuyển bưu cục`,
          errorCode: 'ERR_SHIPPER_BUSY',
        });
      }
      shipper.hubCode = target.hubCode;
    }
    if (dto.vehiclePlate) {
      shipper.vehiclePlate = dto.vehiclePlate.trim().toUpperCase();
    }
    return this.shipperRepo.save(shipper);
  }

  /**
   * Nội bộ (UC24 → UC25): User Service báo Shipper vừa được Admin duyệt.
   * Tạo hồ sơ tác nghiệp để tài xế xuất hiện ngay trên Dashboard và nhận được đơn.
   */
  async syncApprovedShipper(dto: InternalShipperSyncDto) {
    const shipperCode = dto.shipperCode.trim();
    let hubCode = (dto.hubCode || '').trim().toUpperCase();
    if (!hubCode || !(await this.hubRepo.findOneBy({ hubCode }))) {
      this.logger.warn(`Hub '${hubCode}' của ${shipperCode} không tồn tại, gán tạm về HUB-Q1`);
      hubCode = 'HUB-Q1';
    }
    let shipper = await this.shipperRepo.findOneBy({ shipperCode });
    if (!shipper) {
      shipper = this.shipperRepo.create({
        shipperCode,
        fullName: dto.fullName.trim(),
        phone: (dto.phone || '').trim(),
        hubCode,
        vehiclePlate: 'CHUA-CAP-NHAT',
        isOnline: false,
        activeOrdersCount: 0,
        codHolding: 0,
      });
    } else {
      shipper.fullName = dto.fullName.trim();
      if (dto.phone) shipper.phone = dto.phone.trim();
      if (Number(shipper.activeOrdersCount || 0) === 0) shipper.hubCode = hubCode;
    }
    return this.shipperRepo.save(shipper);
  }

  /**
   * Nội bộ (UC04 → Dispatch): tài xế vừa sửa họ tên / SĐT ở User Service.
   * Chỉ cập nhật tài xế đã có trong danh bạ (tài xế chưa duyệt thì bỏ qua).
   */
  async syncShipperProfile(shipperCode: string, dto: InternalShipperProfileDto): Promise<ShipperProfileSyncResult> {
    const code = shipperCode.trim();
    const shipper = await this.shipperRepo.findOneBy({ shipperCode: code });
    if (!shipper) {
      return { shipperCode: code, fullName: null, updated: false, ordersUpdated: 0 };
    }
    const result = await applyShipperProfile(this.shipperRepo, this.orderRepo, shipper, dto.fullName, dto.phone);
    if (result.updated) {
      this.logger.log(`Đồng bộ hồ sơ ${code}: "${result.fullName}", cập nhật ${result.ordersUpdated} đơn đang xử lý`);
    }
    return result;
  }

  private async requireHub(hubCode: string) {
    const hub = await this.hubRepo.findOneBy({ hubCode: hubCode.trim().toUpperCase() });
    if (!hub) {
      throw new NotFoundException({
        message: `Không tìm thấy bưu cục ${hubCode}`,
        errorCode: 'ERR_HUB_NOT_FOUND',
        field: 'hubCode',
      });
    }
    return hub;
  }
}
