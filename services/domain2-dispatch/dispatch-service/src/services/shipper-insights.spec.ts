import { ShipperInsightsService, maskName } from './shipper-insights.service';
import { DispatchService } from './dispatch.service';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { HubEntity } from '../entities/hub.entity';
import { DeliveryLogEntity } from '../entities/delivery-log.entity';
import { fakeMessaging, makeOrder, makeShipper } from '../testing/fixtures';

async function build() {
  const orderRepo = new InMemoryRepository<DispatchOrderEntity>('trackingCode');
  const shipperRepo = new InMemoryRepository<ShipperEntity>('shipperCode');
  const hubRepo = new InMemoryRepository<HubEntity>('hubCode');
  const logRepo = new InMemoryRepository<DeliveryLogEntity>('id', true);
  const messaging = fakeMessaging();
  const dispatch = new DispatchService(orderRepo as any, shipperRepo as any, hubRepo as any, messaging as any, logRepo as any);
  const insights = new ShipperInsightsService(orderRepo as any, shipperRepo as any, hubRepo as any, logRepo as any);
  await hubRepo.save({ hubCode: 'HUB-Q1', hubName: 'Bưu cục Q1', district: 'Quận 1', address: '', lat: 10.7769, lng: 106.7009 });
  await shipperRepo.save(makeShipper('SHIPPER_01'));
  return { orderRepo, shipperRepo, logRepo, dispatch, insights };
}

describe('UC23 – thống kê thu nhập & hiệu suất', () => {
  it('logs every operation and aggregates today earnings / success rate', async () => {
    const { orderRepo, dispatch, insights } = await build();
    await orderRepo.save(makeOrder('A', 'WAITING_FOR_PICKUP', 'SHIPPER_01', { shippingFee: 35000 }));
    await orderRepo.save(makeOrder('B', 'OUT_FOR_DELIVERY', 'SHIPPER_01', { shippingFee: 35000, codAmount: 450000 }));
    await orderRepo.save(makeOrder('C', 'OUT_FOR_DELIVERY', 'SHIPPER_01', { shippingFee: 20000 }));

    await dispatch.confirmPickup('A', {}, 'SHIPPER_01');
    await dispatch.confirmDelivery('B', { codCollected: true }, 'SHIPPER_01');
    await dispatch.reportFailure('C', { reason: 'Khách vắng nhà' }, 'SHIPPER_01');

    const stats = await insights.getStats('SHIPPER_01', '7');
    expect(stats.daily).toHaveLength(7);
    expect(stats.today).toMatchObject({ pickups: 1, delivered: 1, failed: 1, codCollected: 450000, successRate: 50 });
    // 2.000 (lấy) + 8.000 + 10% * 35.000 = 11.500 (giao) + 3.000 (thất bại)
    expect(stats.today.earnings).toBe(2000 + 11500 + 3000);
    expect(stats.totals.successRate).toBe(50);
  });

  it('validates the day range', async () => {
    const { insights } = await build();
    await expect(insights.getStats('SHIPPER_01', '0')).rejects.toMatchObject({ response: { errorCode: 'ERR_INVALID_RANGE' } });
    await expect(insights.getStats('SHIPPER_01', '40')).rejects.toMatchObject({ response: { errorCode: 'ERR_INVALID_RANGE' } });
  });
});

describe('UC31 – GPS & vị trí tài xế khi tra cứu', () => {
  it('accepts GPS only while online and inside Vietnam', async () => {
    const { insights, shipperRepo } = await build();
    await expect(insights.updateLocation('SHIPPER_01', { lat: 48.8, lng: 2.3 })).rejects.toMatchObject({
      response: { errorCode: 'ERR_LOCATION_OUT_OF_RANGE' },
    });
    const ok = await insights.updateLocation('SHIPPER_01', { lat: 10.78, lng: 106.7, accuracy: 12 });
    expect(ok).toMatchObject({ lat: 10.78, lng: 106.7, accuracy: 12 });
    await shipperRepo.save({ ...(await shipperRepo.findOneBy({ shipperCode: 'SHIPPER_01' }))!, isOnline: false });
    await expect(insights.updateLocation('SHIPPER_01', { lat: 10.78, lng: 106.7 })).rejects.toMatchObject({
      response: { errorCode: 'ERR_SHIPPER_OFFLINE' },
    });
  });

  it('publishes the shipper position only for orders out for delivery, with a masked name', async () => {
    const { insights, orderRepo } = await build();
    await orderRepo.save(makeOrder('OUT', 'OUT_FOR_DELIVERY', 'SHIPPER_01'));
    await orderRepo.save(makeOrder('WAIT', 'WAITING_FOR_PICKUP', 'SHIPPER_01'));

    const none = await insights.getPublicShipperLocation('OUT');
    expect(none.available).toBe(false); // chưa gửi GPS

    await insights.updateLocation('SHIPPER_01', { lat: 10.8, lng: 106.72 });
    const live = (await insights.getPublicShipperLocation('OUT')) as any;
    expect(live.available).toBe(true);
    expect(live.shipperName).toBeUndefined(); // tên tài xế chỉ hiện sau khi xác minh SĐT ở Tracking
    expect(live.distanceKm).toBeGreaterThan(0);
    expect(live.etaMinutes).toBeGreaterThanOrEqual(1);

    const hidden = await insights.getPublicShipperLocation('WAIT');
    expect(hidden.available).toBe(false);
    await expect(insights.getPublicShipperLocation('NOPE')).rejects.toMatchObject({ response: { errorCode: 'ERR_ORDER_NOT_FOUND' } });
  });

  it('masks names safely', () => {
    expect(maskName('Lê Hoàng Nam')).toBe('Nam (L. H.)');
    expect(maskName('')).toBe('Tài xế SPX');
  });
});

describe('UC19 – lộ trình tối ưu', () => {
  it('orders delivery stops from the hub and reports savings + Google Maps link', async () => {
    const { insights, orderRepo } = await build();
    const districts = ['TP. Thủ Đức', 'Quận 5', 'Quận Bình Thạnh', 'Quận 7', 'Quận Gò Vấp'];
    for (const [i, d] of districts.entries()) {
      await orderRepo.save(makeOrder(`R${i}`, 'OUT_FOR_DELIVERY', 'SHIPPER_01', { receiverDistrict: d, receiverAddress: `${i} Đường A` }));
    }
    await orderRepo.save(makeOrder('PICK', 'WAITING_FOR_PICKUP', 'SHIPPER_01'));

    const route = await insights.getOptimizedRoute('SHIPPER_01', 'delivery');
    expect(route.origin.source).toBe('HUB');
    expect(route.totalStops).toBe(5);
    expect(route.stops.map((s) => s.sequence)).toEqual([1, 2, 3, 4, 5]);
    expect(route.totalDistanceKm).toBeLessThanOrEqual(route.naiveDistanceKm);
    expect(route.googleMapsUrl).toContain('https://www.google.com/maps/dir/');
    expect(route.stops[4].cumulativeDistanceKm).toBeCloseTo(route.totalDistanceKm, 1);

    const pickup = await insights.getOptimizedRoute('SHIPPER_01', 'pickup');
    expect(pickup.stops.map((s) => s.trackingCode)).toEqual(['PICK']);
    await expect(insights.getOptimizedRoute('SHIPPER_01', 'xyz')).rejects.toMatchObject({
      response: { errorCode: 'ERR_INVALID_ROUTE_TYPE' },
    });
  });

  it('starts from the live GPS position when it is fresh', async () => {
    const { insights, orderRepo } = await build();
    await orderRepo.save(makeOrder('R1', 'OUT_FOR_DELIVERY', 'SHIPPER_01'));
    await insights.updateLocation('SHIPPER_01', { lat: 10.85, lng: 106.75 });
    const route = await insights.getOptimizedRoute('SHIPPER_01', 'delivery');
    expect(route.origin).toMatchObject({ source: 'GPS', lat: 10.85, lng: 106.75 });
  });
});
