import { DispatchService } from './dispatch.service';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { HubEntity } from '../entities/hub.entity';
import { DeliveryLogEntity } from '../entities/delivery-log.entity';

function buildService() {
  const orderRepo = new InMemoryRepository<DispatchOrderEntity>('trackingCode');
  const shipperRepo = new InMemoryRepository<ShipperEntity>('shipperCode');
  const hubRepo = new InMemoryRepository<HubEntity>('hubCode');
  const published: Record<string, any>[] = [];
  const messaging = {
    registerOrderEventHandler: jest.fn(),
    publishDispatchStatusUpdated: jest.fn(async (e: Record<string, any>) => {
      published.push(e);
    }),
  };
  const service = new DispatchService(
    orderRepo as any,
    shipperRepo as any,
    hubRepo as any,
    messaging as any,
    new InMemoryRepository<DeliveryLogEntity>('id', true) as any,
  );
  return { service, orderRepo, shipperRepo, published };
}

function order(code: string, status: string, shipper: string | null = null): DispatchOrderEntity {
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
    createdAt: new Date(),
    updatedAt: new Date(),
  } as DispatchOrderEntity;
}

describe('UC10 – DispatchService.handleOrderCancelledEvent', () => {
  it('cancels an assigned order and frees the shipper slot', async () => {
    const { service, orderRepo, shipperRepo, published } = buildService();
    await orderRepo.save(order('SPX1', 'WAITING_FOR_PICKUP', 'SHIPPER_01'));
    await shipperRepo.save({ shipperCode: 'SHIPPER_01', activeOrdersCount: 2 } as ShipperEntity);

    await service.handleOrderCancelledEvent({ trackingCode: 'SPX1', cancelReason: 'Đổi ý' });

    expect((await orderRepo.findOneBy({ trackingCode: 'SPX1' }))!.orderStatus).toBe('CANCELLED');
    expect((await shipperRepo.findOneBy({ shipperCode: 'SHIPPER_01' }))!.activeOrdersCount).toBe(1);
    expect(published).toHaveLength(0);
  });

  it('rejects cancellation after pickup and publishes a compensation event', async () => {
    const { service, orderRepo, published } = buildService();
    await orderRepo.save(order('SPX2', 'PICKED_UP', 'SHIPPER_01'));

    await service.handleOrderCancelledEvent({ trackingCode: 'SPX2' });

    expect((await orderRepo.findOneBy({ trackingCode: 'SPX2' }))!.orderStatus).toBe('PICKED_UP');
    expect(published).toHaveLength(1);
    expect(published[0].orderStatus).toBe('PICKED_UP');
    expect(published[0].description).toContain('Không thể hủy');
  });

  it('is idempotent for an already cancelled order', async () => {
    const { service, orderRepo, published } = buildService();
    await orderRepo.save(order('SPX3', 'CANCELLED'));
    await service.handleOrderCancelledEvent({ trackingCode: 'SPX3' });
    expect(published).toHaveLength(0);
  });

  it('blocks shipper pickup of a cancelled order', async () => {
    const { service, orderRepo } = buildService();
    await orderRepo.save(order('SPX4', 'CANCELLED', 'SHIPPER_01'));
    await expect(service.confirmPickup('SPX4', {}, 'SHIPPER_01')).rejects.toThrow(
      /không thể chuyển từ 'CANCELLED' sang 'PICKED_UP'/,
    );
  });
});
