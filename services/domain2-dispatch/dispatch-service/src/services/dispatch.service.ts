import {
  BadRequestException,
  Injectable,
  NotFoundException,
  OnModuleInit,
} from '@nestjs/common';
import { InjectRepository } from '@nestjs/typeorm';
import { Repository } from 'typeorm';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { HubEntity } from '../entities/hub.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import {
  WAYBILL_STATUS,
  WaybillStateMachine,
} from '../domain/waybill-state-machine';
import {
  AssignShipperDto,
  DeliverConfirmDto,
  FailDeliveryDto,
  PickupConfirmDto,
  TransitUpdateDto,
  UpdateOrderStatusDto,
} from '../dto/dispatch.dto';
import { MessagingService } from '../messaging/messaging.service';
import { DeliveryLogEntity } from '../entities/delivery-log.entity';
import { approximateCoordinates } from '../domain/geo';
import { scheduleEnrichment } from '../common/geo-enrichment';
import { computeEarning, DeliveryAction } from '../domain/shipper-earnings';
import { applyShipperProfile, decodeHeaderName } from './shipper-profile-sync';

@Injectable()
export class DispatchService implements OnModuleInit {
  constructor(
    @InjectRepository(DispatchOrderEntity)
    private readonly orderRepo: Repository<DispatchOrderEntity>,
    @InjectRepository(ShipperEntity)
    private readonly shipperRepo: Repository<ShipperEntity>,
    @InjectRepository(HubEntity)
    private readonly hubRepo: Repository<HubEntity>,
    private readonly messagingService: MessagingService,
    @InjectRepository(DeliveryLogEntity)
    private readonly logRepo: Repository<DeliveryLogEntity>,
  ) {}

  /** UC26 (mở rộng): hook chạy sau khi nhận đơn mới – AutoAssignService đăng ký để tự động gán (mặc định tắt). */
  private afterOrderCreated?: (order: DispatchOrderEntity) => Promise<void>;

  setAfterOrderCreated(hook: (order: DispatchOrderEntity) => Promise<void>) {
    this.afterOrderCreated = hook;
  }

  /** UC23: ghi nhật ký tác nghiệp kèm thu nhập của Shipper cho từng thao tác. */
  private async logAction(order: DispatchOrderEntity, action: DeliveryAction) {
    if (!order.assignedShipperCode) return;
    await this.logRepo.save(
      this.logRepo.create({
        trackingCode: order.trackingCode,
        shipperCode: order.assignedShipperCode,
        action,
        codAmount: action === 'DELIVERED' && order.codCollected ? Number(order.codAmount || 0) : 0,
        shippingFee: Number(order.shippingFee || 0),
        earning: computeEarning(action, Number(order.shippingFee || 0)),
        occurredAt: new Date(),
      }),
    );
  }

  onModuleInit() {
    this.messagingService.registerOrderEventHandler('order.created', async (event) => {
      await this.handleOrderCreatedEvent(event);
    });
    this.messagingService.registerOrderEventHandler('order.cancelled', async (event) => {
      await this.handleOrderCancelledEvent(event);
    });
    this.messagingService.registerOrderEventHandler('order.eta.recalculated', async (event) => {
      await this.handleEtaRecalculatedEvent(event);
    });
  }

  async handleEtaRecalculatedEvent(event: Record<string, any>) {
    const trackingCode = String(event.trackingCode || '').trim();
    if (!trackingCode) return;

    const order = await this.orderRepo.findOneBy({ trackingCode });
    if (!order) return;

    if (event.estimatedDeliveryFrom) order.estimatedDeliveryFrom = String(event.estimatedDeliveryFrom);
    if (event.estimatedDeliveryTo) order.estimatedDeliveryTo = String(event.estimatedDeliveryTo);
    if (event.routeType) order.routeType = String(event.routeType);
    await this.orderRepo.save(order);
  }

  /**
   * UC10 (Choreography SAGA): Miền 1 đã hủy đơn, Miền 2 thu hồi đơn khỏi tài xế.
   * Nếu tài xế đã lấy hàng trước khi nhận lệnh hủy, Miền 2 từ chối và phát sự kiện
   * bù trừ (dispatch.status.updated) với trạng thái thật để Miền 1 khôi phục đơn.
   */
  async handleOrderCancelledEvent(event: Record<string, any>) {
    const trackingCode = String(event.trackingCode || '').trim();
    if (!trackingCode) return;

    const order = await this.orderRepo.findOneBy({ trackingCode });
    if (!order || order.orderStatus === WAYBILL_STATUS.CANCELLED) return;

    if (!WaybillStateMachine.canCancel(order.orderStatus)) {
      await this.messagingService.publishDispatchStatusUpdated({
        trackingCode: order.trackingCode,
        orderStatus: order.orderStatus,
        hubCode: order.hubCode,
        assignedShipperCode: order.assignedShipperCode,
        assignedShipperName: order.assignedShipperName,
        deliveryAttempts: order.deliveryAttempts,
        location: order.hubCode,
        description: `Không thể hủy đơn: tài xế đã lấy hàng (trạng thái ${order.orderStatus}). Đơn tiếp tục được vận chuyển.`,
        actorCode: 'DISPATCH',
      });
      return;
    }

    const previousShipperCode = order.assignedShipperCode;
    const wasAssigned = order.orderStatus === WAYBILL_STATUS.WAITING_FOR_PICKUP;
    order.orderStatus = WAYBILL_STATUS.CANCELLED;
    await this.orderRepo.save(order);

    if (wasAssigned && previousShipperCode) {
      const shipper = await this.shipperRepo.findOneBy({ shipperCode: previousShipperCode });
      if (shipper) {
        shipper.activeOrdersCount = Math.max(0, Number(shipper.activeOrdersCount || 0) - 1);
        await this.shipperRepo.save(shipper);
      }
    }
  }

  async handleOrderCreatedEvent(event: Record<string, any>) {
    const trackingCode = String(event.trackingCode || '').trim();
    if (!trackingCode) return;

    const existing = await this.orderRepo.findOneBy({ trackingCode });
    if (existing) return;

    const senderDistrict = String(event.senderDistrict || 'Quận 1');
    const receiverDistrict = String(event.receiverDistrict || 'Quận 1');
    const senderExact = isFiniteNumber(event.senderLat) && isFiniteNumber(event.senderLng);
    const receiverExact = isFiniteNumber(event.receiverLat) && isFiniteNumber(event.receiverLng);
    // Lưu ngay tọa độ xấp xỉ để không làm chậm luồng tạo đơn; tọa độ thật được bổ sung chạy nền bên dưới
    const senderPoint = senderExact
      ? { lat: Number(event.senderLat), lng: Number(event.senderLng) }
      : approximateCoordinates(senderDistrict, String(event.senderAddress || ''));
    const receiverPoint = receiverExact
      ? { lat: Number(event.receiverLat), lng: Number(event.receiverLng) }
      : approximateCoordinates(receiverDistrict, String(event.receiverAddress || ''));

    const entity = this.orderRepo.create({
      senderLat: senderPoint.lat,
      senderLng: senderPoint.lng,
      receiverLat: receiverPoint.lat,
      receiverLng: receiverPoint.lng,
      senderGeoAccuracy: senderExact ? 'EXACT' : 'APPROXIMATE',
      receiverGeoAccuracy: receiverExact ? 'EXACT' : 'APPROXIMATE',
      trackingCode,
      customerCode: String(event.customerCode || 'SHOP_01'),
      senderName: String(event.senderName || event.customerName || 'Shop'),
      senderPhone: String(event.senderPhone || ''),
      senderAddress: String(event.senderAddress || ''),
      senderDistrict: String(event.senderDistrict || 'Quận 1'),
      receiverName: String(event.receiverName || ''),
      receiverPhone: String(event.receiverPhone || ''),
      receiverAddress: String(event.receiverAddress || ''),
      receiverDistrict: String(event.receiverDistrict || 'Quận 1'),
      itemName: String(event.itemName || 'Kiện hàng'),
      shippingFee: Number(event.shippingFee || 0),
      codAmount: Number(event.codAmount || 0),
      hubCode: String(event.hubCode || 'HUB-Q1'),
      orderStatus: String(event.orderStatus || WAYBILL_STATUS.CREATED),
      assignedShipperCode: null,
      assignedShipperName: null,
      deliveryAttempts: 0,
      estimatedDeliveryFrom: event.estimatedDeliveryFrom ? String(event.estimatedDeliveryFrom) : null,
      estimatedDeliveryTo: event.estimatedDeliveryTo ? String(event.estimatedDeliveryTo) : null,
      routeType: event.routeType ? String(event.routeType) : null,
    });
    const saved = await this.orderRepo.save(entity);
    // SOA: gọi Geocoding Service (tìm qua Consul) để lấy tọa độ thật – chạy nền, lỗi thì giữ tọa độ xấp xỉ
    if (!senderExact || !receiverExact) scheduleEnrichment(this.orderRepo, trackingCode);
    if (this.afterOrderCreated && saved.orderStatus === WAYBILL_STATUS.CREATED) {
      await this.afterOrderCreated(saved);
    }
  }

  async getDashboard(filters: { status?: string; hubCode?: string; search?: string }) {
    const [allOrders, shippers, hubs] = await Promise.all([
      this.orderRepo.find({ order: { createdAt: 'DESC' } }),
      this.shipperRepo.find({ order: { shipperCode: 'ASC' } }),
      this.hubRepo.find({ order: { hubCode: 'ASC' } }),
    ]);

    const byStatus: Record<string, number> = {
      CREATED: 0,
      WAITING_FOR_PICKUP: 0,
      PICKED_UP: 0,
      IN_TRANSIT: 0,
      OUT_FOR_DELIVERY: 0,
      DELIVERED: 0,
      FAILED: 0,
      CANCELLED: 0,
    };

    let totalCodAmount = 0;
    for (const o of allOrders) {
      byStatus[o.orderStatus] = (byStatus[o.orderStatus] || 0) + 1;
      totalCodAmount += Number(o.codAmount || 0);
    }

    const filteredOrders = allOrders.filter((o) => {
      if (filters.status && filters.status !== 'ALL' && o.orderStatus !== filters.status) {
        return false;
      }
      if (filters.hubCode && filters.hubCode !== 'ALL' && o.hubCode !== filters.hubCode) {
        return false;
      }
      if (filters.search) {
        const q = filters.search.trim().toLowerCase();
        const hay = `${o.trackingCode} ${o.senderName} ${o.receiverName} ${o.receiverPhone} ${o.assignedShipperCode || ''}`.toLowerCase();
        if (!hay.includes(q)) return false;
      }
      return true;
    });

    return {
      summary: {
        totalOrders: allOrders.length,
        byStatus,
        totalCodAmount,
        onlineShippers: shippers.filter((s) => s.isOnline).length,
        totalShippers: shippers.length,
      },
      orders: filteredOrders,
      shippers,
      hubs,
    };
  }

  async listHubs() {
    return this.hubRepo.find({ order: { hubCode: 'ASC' } });
  }

  async listShippers() {
    return this.shipperRepo.find({ order: { shipperCode: 'ASC' } });
  }

  async assignShipper(dto: AssignShipperDto, actorCode?: string, description?: string) {
    const order = await this.findOrderOrThrow(dto.trackingCode);
    const shipper = await this.shipperRepo.findOneBy({
      shipperCode: dto.shipperCode.trim(),
    });
    if (!shipper) {
      throw new NotFoundException({
        message: `Không tìm thấy tài xế với mã ${dto.shipperCode}`,
        errorCode: 'ERR_SHIPPER_NOT_FOUND',
        field: 'shipperCode',
      });
    }

    WaybillStateMachine.validateTransition(
      order.orderStatus,
      WAYBILL_STATUS.WAITING_FOR_PICKUP,
      order.deliveryAttempts,
    );

    if (dto.hubCode && !(await this.hubRepo.findOneBy({ hubCode: dto.hubCode.trim() }))) {
      throw new NotFoundException({
        message: `Không tìm thấy bưu cục ${dto.hubCode}`,
        errorCode: 'ERR_HUB_NOT_FOUND',
        field: 'hubCode',
      });
    }

    order.orderStatus = WAYBILL_STATUS.WAITING_FOR_PICKUP;
    order.assignedShipperCode = shipper.shipperCode;
    order.assignedShipperName = shipper.fullName;
    if (dto.hubCode) {
      order.hubCode = dto.hubCode.trim();
    }

    const saved = await this.orderRepo.save(order);
    shipper.activeOrdersCount = Number(shipper.activeOrdersCount || 0) + 1;
    await this.shipperRepo.save(shipper);

    await this.messagingService.publishDispatchStatusUpdated({
      trackingCode: saved.trackingCode,
      orderStatus: saved.orderStatus,
      hubCode: saved.hubCode,
      assignedShipperCode: saved.assignedShipperCode,
      assignedShipperName: saved.assignedShipperName,
      deliveryAttempts: saved.deliveryAttempts,
      location: saved.hubCode,
      description: description || `Đã điều phối tài xế ${shipper.fullName} (${shipper.shipperCode}) đến lấy hàng`,
      actorCode: actorCode || 'ADMIN_01',
    });

    return saved;
  }

  async getOrCreateShipperProfile(
    shipperCode: string,
    fullName?: string,
    phone?: string,
    hubCode?: string,
  ) {
    let shipper = await this.shipperRepo.findOneBy({ shipperCode });
    const headerName = decodeHeaderName(fullName);
    if (shipper) {
      // Tự đồng bộ: JWT (User Service) mang họ tên mới nhất sau UC04. Phòng khi lệnh đồng bộ nội bộ bị lỡ.
      if (headerName && headerName !== shipper.fullName) {
        await applyShipperProfile(this.shipperRepo, this.orderRepo, shipper, headerName);
        shipper = (await this.shipperRepo.findOneBy({ shipperCode })) ?? shipper;
      }
    } else {
      shipper = this.shipperRepo.create({
        shipperCode,
        fullName: headerName || shipperCode,
        phone: phone || '0911999999',
        hubCode: hubCode || 'HUB-Q1',
        vehiclePlate: '59X1-000.99',
        isOnline: true,
        activeOrdersCount: 0,
        codHolding: 0,
      });
      shipper = await this.shipperRepo.save(shipper);
    }
    return shipper;
  }

  async updateShipperOnlineStatus(
    shipperCode: string,
    isOnline: boolean,
    fullName?: string,
    phone?: string,
    hubCode?: string,
  ) {
    const shipper = await this.getOrCreateShipperProfile(
      shipperCode,
      fullName,
      phone,
      hubCode,
    );
    shipper.isOnline = isOnline;
    return this.shipperRepo.save(shipper);
  }

  async getShipperOrders(shipperCode: string, status?: string, tab?: string) {
    const all = await this.orderRepo.find({
      where: { assignedShipperCode: shipperCode },
      order: { updatedAt: 'DESC' },
    });

    return all.filter((o) => {
      if (status && status !== 'ALL') {
        return o.orderStatus === status;
      }
      if (tab === 'pickup') {
        return o.orderStatus === WAYBILL_STATUS.WAITING_FOR_PICKUP;
      }
      if (tab === 'delivery') {
        return [
          WAYBILL_STATUS.PICKED_UP,
          WAYBILL_STATUS.IN_TRANSIT,
          WAYBILL_STATUS.OUT_FOR_DELIVERY,
        ].includes(o.orderStatus as any);
      }
      if (tab === 'history') {
        return [
          WAYBILL_STATUS.DELIVERED,
          WAYBILL_STATUS.FAILED,
          WAYBILL_STATUS.CANCELLED,
        ].includes(o.orderStatus as any);
      }
      return true;
    });
  }

  async confirmPickup(
    trackingCode: string,
    dto: PickupConfirmDto,
    actorCode?: string,
  ) {
    const order = await this.findOrderOrThrow(trackingCode);
    if (
      dto.scannedBarcode &&
      dto.scannedBarcode.trim().toUpperCase() !== order.trackingCode.toUpperCase()
    ) {
      throw new BadRequestException({
        message: `Mã vạch quét được (${dto.scannedBarcode}) không khớp với vận đơn ${order.trackingCode}`,
        errorCode: 'ERR_BARCODE_MISMATCH',
        field: 'scannedBarcode',
      });
    }

    WaybillStateMachine.validateTransition(
      order.orderStatus,
      WAYBILL_STATUS.PICKED_UP,
      order.deliveryAttempts,
    );

    order.orderStatus = WAYBILL_STATUS.PICKED_UP;
    const saved = await this.orderRepo.save(order);
    await this.logAction(saved, 'PICKED_UP');

    await this.messagingService.publishDispatchStatusUpdated({
      trackingCode: saved.trackingCode,
      orderStatus: saved.orderStatus,
      hubCode: saved.hubCode,
      assignedShipperCode: saved.assignedShipperCode,
      assignedShipperName: saved.assignedShipperName,
      deliveryAttempts: saved.deliveryAttempts,
      location: `${saved.senderAddress}, ${saved.senderDistrict}`,
      description:
        dto.note ||
        `Tài xế ${saved.assignedShipperName || saved.assignedShipperCode || ''} đã lấy hàng thành công từ Shop`,
      actorCode: actorCode || saved.assignedShipperCode || 'SHIPPER',
    });

    return saved;
  }

  async advanceTransit(
    trackingCode: string,
    dto: TransitUpdateDto,
    actorCode?: string,
  ) {
    const order = await this.findOrderOrThrow(trackingCode);
    const inferredTarget =
      dto.targetStatus ||
      (order.orderStatus === WAYBILL_STATUS.PICKED_UP
        ? WAYBILL_STATUS.IN_TRANSIT
        : WAYBILL_STATUS.OUT_FOR_DELIVERY);

    WaybillStateMachine.validateTransition(
      order.orderStatus,
      inferredTarget,
      order.deliveryAttempts,
    );

    order.orderStatus = inferredTarget;
    if (dto.hubCode) {
      order.hubCode = dto.hubCode.trim();
    }
    const saved = await this.orderRepo.save(order);

    const defaultDesc =
      inferredTarget === WAYBILL_STATUS.IN_TRANSIT
        ? `Kiện hàng đang được trung chuyển tại ${saved.hubCode}`
        : `Tài xế ${saved.assignedShipperName || saved.assignedShipperCode || ''} đang đi giao kiện hàng tới ${saved.receiverDistrict}`;

    await this.messagingService.publishDispatchStatusUpdated({
      trackingCode: saved.trackingCode,
      orderStatus: saved.orderStatus,
      hubCode: saved.hubCode,
      assignedShipperCode: saved.assignedShipperCode,
      assignedShipperName: saved.assignedShipperName,
      deliveryAttempts: saved.deliveryAttempts,
      location: saved.hubCode,
      description: dto.note || defaultDesc,
      actorCode: actorCode || saved.assignedShipperCode || 'DISPATCH',
    });

    return saved;
  }

  async confirmDelivery(
    trackingCode: string,
    dto: DeliverConfirmDto,
    actorCode?: string,
  ) {
    const order = await this.findOrderOrThrow(trackingCode);
    WaybillStateMachine.validateTransition(
      order.orderStatus,
      WAYBILL_STATUS.DELIVERED,
      order.deliveryAttempts,
    );

    if (Number(order.codAmount) > 0 && dto.codCollected !== true) {
      throw new BadRequestException('Phải xác nhận đã thu đủ COD trước khi hoàn tất đơn');
    }
    // UC33: dùng ảnh xác nhận đã upload thật (POST /orders/:code/proof); không còn sinh URL giả.
    const proofUrl = dto.proofImageUrl || order.proofImageUrl || null;
    if (!proofUrl && (process.env.PROOF_PHOTO_REQUIRED || 'false').toLowerCase() === 'true') {
      throw new BadRequestException({
        message: 'Vui lòng chụp và tải lên ảnh xác nhận giao hàng trước khi hoàn tất đơn',
        errorCode: 'ERR_PROOF_PHOTO_REQUIRED',
        field: 'proofImageUrl',
      });
    }

    order.orderStatus = WAYBILL_STATUS.DELIVERED;
    order.deliveryAttempts = Number(order.deliveryAttempts || 0) + 1;
    order.proofImageUrl = proofUrl;
    order.receiverSignature = dto.receiverSignature || order.receiverName;
    order.codCollected = dto.codCollected !== undefined ? dto.codCollected : true;
    order.failReason = null;
    order.deliveredAt = new Date();

    const saved = await this.orderRepo.save(order);
    await this.logAction(saved, 'DELIVERED');

    if (saved.assignedShipperCode) {
      const shipper = await this.shipperRepo.findOneBy({
        shipperCode: saved.assignedShipperCode,
      });
      if (shipper) {
        shipper.activeOrdersCount = Math.max(0, Number(shipper.activeOrdersCount || 0) - 1);
        if (saved.codCollected) {
          shipper.codHolding = Number(shipper.codHolding || 0) + Number(saved.codAmount || 0);
        }
        await this.shipperRepo.save(shipper);
      }
    }

    await this.messagingService.publishDispatchStatusUpdated({
      trackingCode: saved.trackingCode,
      orderStatus: saved.orderStatus,
      hubCode: saved.hubCode,
      assignedShipperCode: saved.assignedShipperCode,
      assignedShipperName: saved.assignedShipperName,
      deliveryAttempts: saved.deliveryAttempts,
      proofImageUrl: saved.proofImageUrl,
      receiverSignature: saved.receiverSignature,
      codCollected: saved.codCollected,
      location: `${saved.receiverAddress}, ${saved.receiverDistrict}`,
      description:
        dto.note ||
        `Giao hàng thành công cho ${saved.receiverName}. Đã thu COD ${Number(saved.codAmount).toLocaleString('vi-VN')}đ`,
      actorCode: actorCode || saved.assignedShipperCode || 'SHIPPER',
    });

    return saved;
  }

  async reportFailure(
    trackingCode: string,
    dto: FailDeliveryDto,
    actorCode?: string,
  ) {
    const order = await this.findOrderOrThrow(trackingCode);
    WaybillStateMachine.validateTransition(
      order.orderStatus,
      WAYBILL_STATUS.FAILED,
      order.deliveryAttempts,
    );

    order.orderStatus = WAYBILL_STATUS.FAILED;
    order.deliveryAttempts = Number(order.deliveryAttempts || 0) + 1;
    order.failReason = dto.reason.trim();
    const saved = await this.orderRepo.save(order);
    await this.logAction(saved, 'FAILED');

    await this.messagingService.publishDispatchStatusUpdated({
      trackingCode: saved.trackingCode,
      orderStatus: saved.orderStatus,
      hubCode: saved.hubCode,
      assignedShipperCode: saved.assignedShipperCode,
      assignedShipperName: saved.assignedShipperName,
      deliveryAttempts: saved.deliveryAttempts,
      failReason: saved.failReason,
      location: `${saved.receiverAddress}, ${saved.receiverDistrict}`,
      description: `Giao hàng thất bại (Lần ${saved.deliveryAttempts}/3): ${saved.failReason}`,
      actorCode: actorCode || saved.assignedShipperCode || 'SHIPPER',
    });

    return saved;
  }

  async updateStatusValidated(
    trackingCode: string,
    dto: UpdateOrderStatusDto,
    actorCode?: string,
  ) {
    const order = await this.findOrderOrThrow(trackingCode);
    WaybillStateMachine.validateTransition(
      order.orderStatus,
      dto.targetStatus,
      order.deliveryAttempts,
    );

    if (dto.targetStatus === WAYBILL_STATUS.DELIVERED) {
      return this.confirmDelivery(trackingCode, {}, actorCode);
    }
    if (dto.targetStatus === WAYBILL_STATUS.WAITING_FOR_PICKUP) {
      throw new BadRequestException('Vui lòng dùng chức năng phân công lấy hàng');
    }
    if ([WAYBILL_STATUS.IN_TRANSIT, WAYBILL_STATUS.OUT_FOR_DELIVERY].some((status) => status === dto.targetStatus)) {
      return this.advanceTransit(trackingCode, { targetStatus: dto.targetStatus }, actorCode);
    }
    if (dto.targetStatus === WAYBILL_STATUS.FAILED && (!dto.reason || !dto.reason.trim())) {
      throw new BadRequestException({
        message: 'Bắt buộc phải nhập lý do khi cập nhật trạng thái giao thất bại',
        errorCode: 'ERR_MISSING_FAIL_REASON',
        field: 'reason',
      });
    }

    order.orderStatus = dto.targetStatus;
    if (dto.hubCode) order.hubCode = dto.hubCode.trim();
    if (dto.shipperCode) {
      order.assignedShipperCode = dto.shipperCode.trim();
    }
    if (dto.targetStatus === WAYBILL_STATUS.FAILED) {
      order.deliveryAttempts = Number(order.deliveryAttempts || 0) + 1;
      order.failReason = dto.reason!.trim();
    }

    const saved = await this.orderRepo.save(order);

    await this.messagingService.publishDispatchStatusUpdated({
      trackingCode: saved.trackingCode,
      orderStatus: saved.orderStatus,
      hubCode: saved.hubCode,
      assignedShipperCode: saved.assignedShipperCode,
      assignedShipperName: saved.assignedShipperName,
      deliveryAttempts: saved.deliveryAttempts,
      failReason: saved.failReason,
      location: saved.hubCode,
      description:
        dto.reason || `Cập nhật trạng thái vận đơn sang ${saved.orderStatus}`,
      actorCode: actorCode || 'SYSTEM',
    });

    return saved;
  }

  async findOrderOrThrow(trackingCode: string): Promise<DispatchOrderEntity> {
    const order = await this.orderRepo.findOneBy({
      trackingCode: trackingCode.trim(),
    });
    if (!order) {
      throw new NotFoundException({
        message: `Không tìm thấy vận đơn ${trackingCode} trong hệ thống điều phối`,
        errorCode: 'ERR_ORDER_NOT_FOUND',
        field: 'trackingCode',
      });
    }
    return order;
  }
}

function isFiniteNumber(v: unknown): boolean {
  return v !== null && v !== undefined && v !== '' && Number.isFinite(Number(v));
}
