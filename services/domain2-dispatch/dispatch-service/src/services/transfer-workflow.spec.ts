import 'reflect-metadata';
import { DataSource } from 'typeorm';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { HubEntity } from '../entities/hub.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { DeliveryLogEntity } from '../entities/delivery-log.entity';
import { DispatchService } from './dispatch.service';
import { fakeMessaging, makeOrder, makeShipper } from '../testing/fixtures';

describe('Chuyển kho và hoàn hàng', () => {
  let db: DataSource;
  let service: DispatchService;
  let messages: ReturnType<typeof fakeMessaging>;

  beforeEach(async () => {
    db = await new DataSource({
      type: 'sqljs',
      entities: [DispatchOrderEntity, HubEntity, ShipperEntity, DeliveryLogEntity],
      synchronize: true,
    }).initialize();
    messages = fakeMessaging();
    service = new DispatchService(
      db.getRepository(DispatchOrderEntity), db.getRepository(ShipperEntity),
      db.getRepository(HubEntity), messages as any, db.getRepository(DeliveryLogEntity),
    );
    await db.getRepository(HubEntity).save([
      { hubCode: 'HUB-Q1', hubName: 'Kho gửi', district: 'Quận 1', address: '1 Lê Lợi', lat: 10.77, lng: 106.7 },
      { hubCode: 'HUB-TD', hubName: 'Kho nhận', district: 'Thủ Đức', address: '2 Võ Văn Ngân', lat: 10.85, lng: 106.75 },
    ]);
    await db.getRepository(ShipperEntity).save([
      makeShipper('SHIPPER_01', { activeOrdersCount: 1 }),
      makeShipper('SHIPPER_02', { hubCode: 'HUB-TD' }),
    ]);
  });

  afterEach(async () => { await db.destroy(); });

  it('chỉ cho giao sau khi xác nhận nhận kho đích và phân công tài xế', async () => {
    const repo = db.getRepository(DispatchOrderEntity);
    await repo.save(makeOrder('FDL-A', 'PICKED_UP', 'SHIPPER_01', { destinationHubCode: 'HUB-TD' }));
    await service.advanceTransit('FDL-A', {}, 'SHIPPER_01');
    await expect(service.advanceTransit('FDL-A', {}, 'SHIPPER_01')).rejects.toThrow();
    await service.confirmOrigin('FDL-A', { destinationHubCode: 'HUB-TD' }, 'ADMIN');
    await service.startTransfer('FDL-A', { destinationHubCode: 'HUB-TD', carrier: 'Xe trung chuyển 1' }, 'ADMIN');
    await expect(service.assignDelivery('FDL-A', { shipperCode: 'SHIPPER_02' }, 'ADMIN')).rejects.toThrow();
    await service.receiveTransfer('FDL-A', 'ADMIN');
    await service.assignDelivery('FDL-A', { shipperCode: 'SHIPPER_02' }, 'ADMIN');
    await expect(service.advanceTransit('FDL-A', {}, 'SHIPPER_01')).rejects.toThrow();
    const result = await service.advanceTransit('FDL-A', {}, 'SHIPPER_02');
    expect(result).toMatchObject({ orderStatus: 'OUT_FOR_DELIVERY', hubCode: 'HUB-TD', assignedShipperCode: 'SHIPPER_02' });
    expect((await db.getRepository(ShipperEntity).findOneByOrFail({ shipperCode: 'SHIPPER_01' })).activeOrdersCount).toBe(0);
    expect((await db.getRepository(ShipperEntity).findOneByOrFail({ shipperCode: 'SHIPPER_02' })).activeOrdersCount).toBe(1);
    expect(messages.published.some((e) => e.hubCode === 'HUB-TD')).toBe(true);
  });

  it('hẹn giao lại và cho phép hoàn hàng sau ba lần thất bại', async () => {
    const repo = db.getRepository(DispatchOrderEntity);
    await repo.save(makeOrder('FDL-B', 'FAILED', 'SHIPPER_01', { deliveryAttempts: 1 }));
    await expect(service.advanceTransit('FDL-B', {}, 'SHIPPER_01')).rejects.toThrow();
    await service.scheduleRedelivery('FDL-B', { shipperCode: 'SHIPPER_01', scheduledAt: new Date(Date.now() + 3600000).toISOString() }, 'ADMIN');
    await expect(service.advanceTransit('FDL-B', {}, 'SHIPPER_01')).rejects.toThrow();
    await repo.update({ trackingCode: 'FDL-B' }, { redeliveryAt: new Date(Date.now() - 1) });
    await service.advanceTransit('FDL-B', {}, 'SHIPPER_01');
    await service.reportFailure('FDL-B', { reason: 'Khách hẹn lại' }, 'SHIPPER_01');
    await repo.update({ trackingCode: 'FDL-B' }, { deliveryAttempts: 3 });
    await expect(service.scheduleRedelivery('FDL-B', { shipperCode: 'SHIPPER_01', scheduledAt: new Date(Date.now() + 3600000).toISOString() }, 'ADMIN')).rejects.toThrow();
    await service.updateStatusValidated('FDL-B', { targetStatus: 'RETURNING' }, 'ADMIN');
    const returned = await service.updateStatusValidated('FDL-B', { targetStatus: 'RETURNED' }, 'ADMIN');
    expect(returned.orderStatus).toBe('RETURNED');
    expect((await db.getRepository(ShipperEntity).findOneByOrFail({ shipperCode: 'SHIPPER_01' })).activeOrdersCount).toBe(0);
  });
});
