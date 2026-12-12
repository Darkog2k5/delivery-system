import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { ShipperEntity } from '../entities/shipper.entity';

/** Dữ liệu mẫu dùng chung cho unit test của Miền 2. */
export function makeOrder(
  code: string,
  status: string,
  shipper: string | null = null,
  extra: Partial<DispatchOrderEntity> = {},
): DispatchOrderEntity {
  return {
    trackingCode: code,
    customerCode: 'SHOP_01',
    senderName: 'Shop',
    senderPhone: '0988000001',
    senderAddress: '120 Lê Lợi',
    senderDistrict: 'Quận 1',
    receiverName: 'Người nhận',
    receiverPhone: '0909000000',
    receiverAddress: '1 Võ Văn Ngân',
    receiverDistrict: 'TP. Thủ Đức',
    itemName: 'Áo',
    shippingFee: 20000,
    codAmount: 100000,
    hubCode: 'HUB-Q1',
    assignedShipperCode: shipper,
    assignedShipperName: shipper,
    orderStatus: status,
    deliveryAttempts: 0,
    failReason: null,
    proofImageUrl: null,
    receiverSignature: null,
    codCollected: false,
    codRemitted: false,
    remittanceCode: null,
    senderLat: null,
    senderLng: null,
    receiverLat: null,
    receiverLng: null,
    deliveredAt: null,
    createdAt: new Date(),
    updatedAt: new Date(),
    ...extra,
  } as DispatchOrderEntity;
}

export function makeShipper(code: string, extra: Partial<ShipperEntity> = {}): ShipperEntity {
  return {
    shipperCode: code,
    fullName: 'Nguyễn Văn Tài',
    phone: '0911000001',
    hubCode: 'HUB-Q1',
    vehiclePlate: '59T1-889.01',
    isOnline: true,
    activeOrdersCount: 0,
    codHolding: 0,
    lastLat: null,
    lastLng: null,
    locationAccuracyM: null,
    lastLocationAt: null,
    updatedAt: new Date(),
    ...extra,
  } as ShipperEntity;
}

export function fakeMessaging() {
  const published: Record<string, any>[] = [];
  const codEvents: Record<string, any>[] = [];
  const notifications: Record<string, any>[] = [];
  return {
    published,
    codEvents,
    notifications,
    registerOrderEventHandler: jest.fn(),
    publishDispatchStatusUpdated: jest.fn(async (e: Record<string, any>) => {
      published.push(e);
    }),
    publishCodRemitted: jest.fn(async (e: Record<string, any>) => {
      codEvents.push(e);
    }),
    publishNotification: jest.fn(async (e: Record<string, any>) => {
      notifications.push(e);
    }),
  };
}
