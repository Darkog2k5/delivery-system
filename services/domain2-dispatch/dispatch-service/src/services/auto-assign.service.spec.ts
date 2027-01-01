import { AutoAssignService } from './auto-assign.service';
import { DispatchService } from './dispatch.service';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { fakeMessaging, makeOrder, makeShipper } from '../testing/fixtures';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { HubEntity } from '../entities/hub.entity';
import { DeliveryLogEntity } from '../entities/delivery-log.entity';
import { DispatchSettingEntity } from '../entities/dispatch-setting.entity';
import { setRoutingTransportForTest } from '../common/routing-client';

function installMockOsrm() {
  setRoutingTransportForTest({
    async route(waypoints) {
      let dist = 0;
      const legs: number[] = [];
      for (let i = 0; i < waypoints.length - 1; i++) {
        const d = Math.round(
          (Math.abs(waypoints[i].lat - waypoints[i + 1].lat) + Math.abs(waypoints[i].lng - waypoints[i + 1].lng)) * 130 * 100,
        ) / 100;
        legs.push(Math.max(0.5, d));
        dist += Math.max(0.5, d);
      }
      return {
        distanceKm: Math.round(dist * 100) / 100,
        durationMinutes: Math.max(2, Math.round(dist * 2.5)),
        legDistancesKm: legs,
        legDurationsMinutes: legs.map((d) => Math.max(2, Math.round(d * 2.5))),
        geometry: waypoints,
        provider: 'OSRM',
      };
    },
    async matrix(points) {
      const distancesKm = points.map((a, i) =>
        points.map((b, j) => (i === j ? 0 : Math.max(0.5, Math.round((Math.abs(a.lat - b.lat) + Math.abs(a.lng - b.lng)) * 130 * 100) / 100))),
      );
      const durationsMinutes = distancesKm.map((row) => row.map((d) => (d === 0 ? 0 : Math.max(2, Math.round(d * 2.5)))));
      return { distancesKm, durationsMinutes, provider: 'OSRM' };
    },
  });
}

function build() {
  const orderRepo = new InMemoryRepository<DispatchOrderEntity>('trackingCode');
  const shipperRepo = new InMemoryRepository<ShipperEntity>('shipperCode');
  const hubRepo = new InMemoryRepository<HubEntity>('hubCode');
  const settingRepo = new InMemoryRepository<DispatchSettingEntity>('settingKey');
  const messaging = fakeMessaging();
  const dispatch = new DispatchService(
    orderRepo as any, shipperRepo as any, hubRepo as any, messaging as any,
    new InMemoryRepository<DeliveryLogEntity>('id', true) as any,
  );
  const auto = new AutoAssignService(orderRepo as any, shipperRepo as any, hubRepo as any, settingRepo as any, dispatch);
  auto.onModuleInit();
  hubRepo.rows.push({ hubCode: 'HUB-Q1', hubName: 'Q1', district: 'Quận 1', address: '', lat: 10.7769, lng: 106.7009 } as HubEntity);
  return { orderRepo, shipperRepo, messaging, dispatch, auto };
}

describe('UC26+ AutoAssignService', () => {
  beforeEach(() => installMockOsrm());
  afterEach(() => setRoutingTransportForTest(null));
  it('mặc định TẮT: đơn mới vẫn ở CREATED cho Admin gán tay', async () => {
    const { auto, dispatch, orderRepo, shipperRepo } = build();
    shipperRepo.rows.push(makeShipper('SHIPPER_01'));
    expect((await auto.getSettings()).enabled).toBe(false);

    await dispatch.handleOrderCreatedEvent({ trackingCode: 'SPXNEW1', hubCode: 'HUB-Q1', senderDistrict: 'Quận 1' });
    expect((await orderRepo.findOneBy({ trackingCode: 'SPXNEW1' }))!.orderStatus).toBe('CREATED');
  });

  it('xem trước không đổi dữ liệu; bấm Tự động gán thì gán và phát sự kiện', async () => {
    const { auto, orderRepo, shipperRepo, messaging } = build();
    shipperRepo.rows.push(makeShipper('SHIPPER_01', { activeOrdersCount: 2 }), makeShipper('SHIPPER_04'));
    orderRepo.rows.push(makeOrder('SPXA', 'CREATED'), makeOrder('SPXB', 'WAITING_FOR_PICKUP', 'SHIPPER_01'));

    const preview = await auto.preview();
    expect(preview).toMatchObject({ totalOrders: 1, assignable: 1 });
    expect(preview.items[0].shipperCode).toBe('SHIPPER_04');
    expect((await orderRepo.findOneBy({ trackingCode: 'SPXA' }))!.orderStatus).toBe('CREATED');

    const result = await auto.run({}, 'ADMIN_01');
    expect(result.assigned).toBe(1);
    const saved = await orderRepo.findOneBy({ trackingCode: 'SPXA' });
    expect(saved).toMatchObject({ orderStatus: 'WAITING_FOR_PICKUP', assignedShipperCode: 'SHIPPER_04' });
    expect((await shipperRepo.findOneBy({ shipperCode: 'SHIPPER_04' }))!.activeOrdersCount).toBe(1);
    expect(messaging.published[0].description).toContain('tự động điều phối');
    expect(messaging.published[0].actorCode).toBe('ADMIN_01');
  });

  it('lọc theo bưu cục và danh sách mã đơn', async () => {
    const { auto, orderRepo, shipperRepo } = build();
    shipperRepo.rows.push(makeShipper('SHIPPER_01'));
    orderRepo.rows.push(makeOrder('SPXA', 'CREATED'), makeOrder('SPXB', 'CREATED'), makeOrder('SPXC', 'CREATED', null, { hubCode: 'HUB-TD' }));
    expect((await auto.preview({ trackingCodes: ['SPXB'] })).items.map((i) => i.trackingCode)).toEqual(['SPXB']);
    expect((await auto.preview({ hubCode: 'HUB-TD' })).items.map((i) => i.trackingCode)).toEqual(['SPXC']);
  });

  it('bật chế độ tự động: gán ngay đơn đang chờ và tự gán đơn mới', async () => {
    const { auto, dispatch, orderRepo, shipperRepo, messaging } = build();
    shipperRepo.rows.push(makeShipper('SHIPPER_01'));
    orderRepo.rows.push(makeOrder('SPXOLD', 'CREATED'));

    const settings = await auto.updateSettings({ enabled: true, maxActiveOrders: 10 }, 'ADMIN_01');
    expect(settings).toMatchObject({ enabled: true, maxActiveOrders: 10, assignedNow: 1, updatedBy: 'ADMIN_01' });

    await dispatch.handleOrderCreatedEvent({ trackingCode: 'SPXNEW2', hubCode: 'HUB-Q1', senderDistrict: 'Quận 1' });
    expect(await orderRepo.findOneBy({ trackingCode: 'SPXNEW2' })).toMatchObject({
      orderStatus: 'WAITING_FOR_PICKUP', assignedShipperCode: 'SHIPPER_01',
    });
    expect(messaging.published.at(-1)!.actorCode).toBe('AUTO_DISPATCH');
  });

  it('bật tự động nhưng không có tài xế phù hợp: đơn mới vẫn được nhận ở CREATED', async () => {
    const { auto, dispatch, orderRepo, shipperRepo } = build();
    shipperRepo.rows.push(makeShipper('SHIPPER_01', { isOnline: false }));
    await auto.updateSettings({ enabled: true });
    await dispatch.handleOrderCreatedEvent({ trackingCode: 'SPXNEW3', hubCode: 'HUB-Q1' });
    expect((await orderRepo.findOneBy({ trackingCode: 'SPXNEW3' }))!.orderStatus).toBe('CREATED');
  });
});
