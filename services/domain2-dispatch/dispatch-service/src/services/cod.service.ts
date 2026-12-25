import {
  BadRequestException,
  ConflictException,
  Injectable,
  NotFoundException,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { Repository } from 'typeorm';
import { CodRemittanceEntity, REMITTANCE_STATUS } from '../entities/cod-remittance.entity';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { WAYBILL_STATUS } from '../domain/waybill-state-machine';
import { ConfirmRemittanceDto, RejectRemittanceDto, RemitCodDto } from '../dto/dispatch.dto';
import { MessagingService } from '../messaging/messaging.service';

/**
 * UC22: Shipper nộp tiền COD cuối ca – Admin (thủ quỹ bưu cục) xác nhận.
 * Quy tắc:
 *  - Phiếu nộp gồm toàn bộ đơn DELIVERED đã thu COD mà chưa nộp; mỗi tài xế chỉ có 1 phiếu chờ duyệt.
 *  - Admin nhập số tiền thực nhận, phải khớp tuyệt đối với phiếu; lệch tiền thì từ chối kèm lý do.
 *  - Khi xác nhận: trừ tiền đang giữ của tài xế, đánh dấu đơn đã nộp và phát sự kiện dispatch.cod.remitted
 *    để Miền 1 chuyển dòng tiền COD của Shop sang trạng thái "đã về công ty" (đầu vào UC12/UC29).
 */
@Injectable()
export class CodService {
  constructor(
    @InjectRepository(CodRemittanceEntity)
    private readonly remittanceRepo: Repository<CodRemittanceEntity>,
    @InjectRepository(DispatchOrderEntity)
    private readonly orderRepo: Repository<DispatchOrderEntity>,
    @InjectRepository(ShipperEntity)
    private readonly shipperRepo: Repository<ShipperEntity>,
    private readonly messagingService: MessagingService,
  ) {}

  /** Đơn đã giao, đã thu COD nhưng chưa nộp và chưa nằm trong phiếu nào. */
  private async unremittedOrders(shipperCode: string) {
    const delivered = await this.orderRepo.find({
      where: { assignedShipperCode: shipperCode, orderStatus: WAYBILL_STATUS.DELIVERED },
      order: { updatedAt: 'ASC' },
    });
    return delivered.filter(
      (o) => o.codCollected && Number(o.codAmount || 0) > 0 && !o.codRemitted && !o.remittanceCode,
    );
  }

  async getShipperCodOverview(shipperCode: string) {
    const shipper = await this.requireShipper(shipperCode);
    const pending = await this.unremittedOrders(shipperCode);
    const remittances = (await this.remittanceRepo.find({
      where: { shipperCode },
      order: { submittedAt: 'DESC' },
    })).slice(0, 20);
    const active = remittances.find((r) => r.status === REMITTANCE_STATUS.SUBMITTED);
    return {
      shipperCode,
      codHolding: Number(shipper.codHolding || 0),
      pendingAmount: pending.reduce((s, o) => s + Number(o.codAmount || 0), 0),
      pendingOrders: pending.map((o) => ({
        trackingCode: o.trackingCode,
        receiverName: o.receiverName,
        codAmount: Number(o.codAmount || 0),
        deliveredAt: o.deliveredAt || o.updatedAt,
      })),
      activeRemittance: active ? this.toView(active) : null,
      history: remittances.map((r) => this.toView(r)),
    };
  }

  async submitRemittance(shipperCode: string, dto: RemitCodDto) {
    const shipper = await this.requireShipper(shipperCode);
    const open = await this.remittanceRepo.findOneBy({
      shipperCode,
      status: REMITTANCE_STATUS.SUBMITTED,
    });
    if (open) {
      throw new ConflictException({
        message: `Phiếu nộp ${open.remittanceCode} đang chờ Admin xác nhận, chưa thể tạo phiếu mới`,
        errorCode: 'ERR_REMITTANCE_PENDING',
      });
    }
    const orders = await this.unremittedOrders(shipperCode);
    if (orders.length === 0) {
      throw new BadRequestException({
        message: 'Không có khoản COD nào cần nộp trong ca này',
        errorCode: 'ERR_NO_COD_TO_REMIT',
      });
    }

    const remittance = this.remittanceRepo.create({
      remittanceCode: await this.nextCode(),
      shipperCode,
      shipperName: shipper.fullName,
      hubCode: shipper.hubCode,
      amount: orders.reduce((s, o) => s + Number(o.codAmount || 0), 0),
      orderCount: orders.length,
      trackingCodes: JSON.stringify(orders.map((o) => o.trackingCode)),
      status: REMITTANCE_STATUS.SUBMITTED,
      note: dto.note?.trim() || null,
      submittedAt: new Date(),
      reviewedBy: null,
      reviewedAt: null,
      reviewNote: null,
    });
    const saved = await this.remittanceRepo.save(remittance);
    for (const o of orders) {
      o.remittanceCode = saved.remittanceCode;
      await this.orderRepo.save(o);
    }
    return this.toView(saved);
  }

  async listRemittances(filters: { status?: string; shipperCode?: string }) {
    const where: Record<string, string> = {};
    if (filters.status && filters.status !== 'ALL') where.status = filters.status;
    if (filters.shipperCode) where.shipperCode = filters.shipperCode;
    const list = await this.remittanceRepo.find({ where, order: { submittedAt: 'DESC' } });
    const pendingAmount = list
      .filter((r) => r.status === REMITTANCE_STATUS.SUBMITTED)
      .reduce((s, r) => s + Number(r.amount || 0), 0);
    return { pendingAmount, remittances: list.map((r) => this.toView(r)) };
  }

  async confirmRemittance(code: string, dto: ConfirmRemittanceDto, actorCode?: string) {
    const remittance = await this.requireSubmitted(code);
    const expected = Number(remittance.amount);
    if (Number(dto.receivedAmount) !== expected) {
      throw new BadRequestException({
        message: `Số tiền thực nhận ${Number(dto.receivedAmount).toLocaleString('vi-VN')}đ không khớp phiếu nộp ${expected.toLocaleString('vi-VN')}đ`,
        errorCode: 'ERR_COD_AMOUNT_MISMATCH',
        data: { errorCode: 'ERR_COD_AMOUNT_MISMATCH', expectedAmount: expected, field: 'receivedAmount' },
      });
    }

    const trackingCodes: string[] = JSON.parse(remittance.trackingCodes || '[]');
    for (const trackingCode of trackingCodes) {
      const o = await this.orderRepo.findOneBy({ trackingCode });
      if (o) {
        o.codRemitted = true;
        await this.orderRepo.save(o);
      }
    }
    const shipper = await this.shipperRepo.findOneBy({ shipperCode: remittance.shipperCode });
    if (shipper) {
      shipper.codHolding = Math.max(0, Number(shipper.codHolding || 0) - expected);
      await this.shipperRepo.save(shipper);
    }

    remittance.status = REMITTANCE_STATUS.CONFIRMED;
    remittance.reviewedBy = actorCode || 'ADMIN';
    remittance.reviewedAt = new Date();
    remittance.reviewNote = dto.note?.trim() || null;
    const saved = await this.remittanceRepo.save(remittance);

    await this.messagingService.publishCodRemitted({
      remittanceCode: saved.remittanceCode,
      shipperCode: saved.shipperCode,
      amount: expected,
      trackingCodes,
      confirmedBy: saved.reviewedBy!,
    });
    await this.messagingService.publishNotification({
      targetUserCode: saved.shipperCode,
      title: `Phiếu nộp tiền ${saved.remittanceCode} đã được xác nhận`,
      message: `Bưu cục đã nhận đủ ${expected.toLocaleString('vi-VN')}đ tiền COD của ${saved.orderCount} đơn.`,
      category: 'COD',
    });
    return this.toView(saved);
  }

  async rejectRemittance(code: string, dto: RejectRemittanceDto, actorCode?: string) {
    const remittance = await this.requireSubmitted(code);
    const trackingCodes: string[] = JSON.parse(remittance.trackingCodes || '[]');
    for (const trackingCode of trackingCodes) {
      const o = await this.orderRepo.findOneBy({ trackingCode });
      if (o && o.remittanceCode === remittance.remittanceCode) {
        o.remittanceCode = null;
        await this.orderRepo.save(o);
      }
    }
    remittance.status = REMITTANCE_STATUS.REJECTED;
    remittance.reviewedBy = actorCode || 'ADMIN';
    remittance.reviewedAt = new Date();
    remittance.reviewNote = dto.note.trim();
    const saved = await this.remittanceRepo.save(remittance);
    await this.messagingService.publishNotification({
      targetUserCode: saved.shipperCode,
      title: `Phiếu nộp tiền ${saved.remittanceCode} bị từ chối`,
      message: `Lý do: ${saved.reviewNote}. Vui lòng kiểm tra và nộp lại.`,
      category: 'COD',
    });
    return this.toView(saved);
  }

  private toView(r: CodRemittanceEntity) {
    return {
      ...r,
      amount: Number(r.amount),
      trackingCodes: JSON.parse(r.trackingCodes || '[]') as string[],
    };
  }

  private async requireSubmitted(code: string) {
    const remittance = await this.remittanceRepo.findOneBy({ remittanceCode: code.trim() });
    if (!remittance) {
      throw new NotFoundException({
        message: `Không tìm thấy phiếu nộp tiền ${code}`,
        errorCode: 'ERR_REMITTANCE_NOT_FOUND',
      });
    }
    if (remittance.status !== REMITTANCE_STATUS.SUBMITTED) {
      throw new BadRequestException({
        message: `Phiếu nộp ${code} đã được xử lý (${remittance.status})`,
        errorCode: 'ERR_REMITTANCE_ALREADY_REVIEWED',
      });
    }
    return remittance;
  }

  private async requireShipper(shipperCode: string) {
    const shipper = await this.shipperRepo.findOneBy({ shipperCode });
    if (!shipper) {
      throw new NotFoundException({
        message: `Không tìm thấy hồ sơ tài xế ${shipperCode}`,
        errorCode: 'ERR_SHIPPER_NOT_FOUND',
      });
    }
    return shipper;
  }

  /** Mã phiếu: CODyyyyMMdd-NNN (đếm tăng trong ngày). */
  private async nextCode(): Promise<string> {
    const day = new Date(Date.now() + 7 * 3600 * 1000).toISOString().slice(0, 10).replace(/-/g, '');
    const all = await this.remittanceRepo.find();
    const todayCount = all.filter((r) => r.remittanceCode.startsWith(`COD${day}`)).length;
    let seq = todayCount + 1;
    let code = `COD${day}-${String(seq).padStart(3, '0')}`;
    while (await this.remittanceRepo.findOneBy({ remittanceCode: code })) {
      seq += 1;
      code = `COD${day}-${String(seq).padStart(3, '0')}`;
    }
    return code;
  }
}
