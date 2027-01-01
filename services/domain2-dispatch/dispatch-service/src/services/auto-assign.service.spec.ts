import { resetRoadRouting } from '../common/road-routing';
import { AutoAssignService } from './auto-assign.service';
import { DispatchService } from './dispatch.service';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { fakeMessaging, makeOrder, makeShipper } from '../testing/fixtures';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { HubEntity } from '../entities/hub.entity';
import { DeliveryLogEntity } from '../entities/delivery-log.entity';
import { DispatchSettingEntity } from '../entities/dispatch-setting.entity';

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

  it('gán theo quãng đường bộ từ OSRM, nhiều đơn chỉ gọi một lần', async () => {
    const realFetch = global.fetch;
    resetRoadRouting();
    process.env.OSRM_URL = 'http://osrm:5000';
    const fetchMock = jest.fn(async (url: string) => {
      const points = url.split('/driving/')[1].split('?')[0].split(';');
      // Mọi chặng xuất phát từ S_NEAR (106.7080) phải đi vòng 6 km, còn lại 1,5 km
      const distances = points.map((a) => points.map((b) => (a === b ? 0 : a.startsWith('106.7080') ? 6000 : 1500)));
      return { ok: true, status: 200, json: async () => ({ code: 'Ok', distances, sources: points.map(() => ({ distance: 1 })) }) };
    });
    global.fetch = fetchMock as any;
    try {
      const { auto, orderRepo, shipperRepo } = build();
      const lastLocationAt = new Date();
      shipperRepo.rows.push(
        makeShipper('S_NEAR', { lastLat: 10.7765, lastLng: 106.708, lastLocationAt }),
        makeShipper('S_FAR', { lastLat: 10.7763, lastLng: 106.69, lastLocationAt }),
      );
      orderRepo.rows.push(
        makeOrder('SPXA', 'CREATED', null, { senderLat: 10.7763, senderLng: 106.7004 }),
        makeOrder('SPXB', 'CREATED', null, { senderLat: 10.778, senderLng: 106.701 }),
      );
      const { items } = await auto.preview();
      expect(items[0]).toMatchObject({ shipperCode: 'S_FAR', distanceKm: 1.5, distanceSource: 'ROAD' });
      expect(fetchMock).toHaveBeenCalledTimes(1);
    } finally {
      global.fetch = realFetch;
      delete process.env.OSRM_URL;
      resetRoadRouting();
    }
  });
});
