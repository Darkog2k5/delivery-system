import { planAutoAssignments } from './auto-assign';
import { makeOrder, makeShipper } from '../testing/fixtures';

const HUBS = [
  { hubCode: 'HUB-Q1', lat: 10.7769, lng: 106.7009 },
  { hubCode: 'HUB-TD', lat: 10.8494, lng: 106.7537 },
];
const NOW = new Date('2026-12-10T03:00:00Z');

function created(code: string, extra = {}) {
  return makeOrder(code, 'CREATED', null, { senderLat: 10.7763, senderLng: 106.7004, ...extra });
}

describe('UC26+ planAutoAssignments', () => {
  it('chỉ chọn tài xế ONLINE cùng bưu cục, ưu tiên người ít đơn nhất', () => {
    const plan = planAutoAssignments(
      [created('SPX1')],
      [
        makeShipper('S_BUSY', { activeOrdersCount: 3 }),
        makeShipper('S_FREE', { activeOrdersCount: 1 }),
        makeShipper('S_OFF', { activeOrdersCount: 0, isOnline: false }),
        makeShipper('S_OTHER_HUB', { activeOrdersCount: 0, hubCode: 'HUB-TD' }),
      ],
      HUBS,
      { now: NOW },
    );
    expect(plan[0].shipperCode).toBe('S_FREE');
    expect(plan[0].loadBefore).toBe(1);
    expect(plan[0].reason).toContain('đang giữ 1 đơn');
  });

  it('bằng tải thì chọn người gần điểm lấy hàng nhất theo GPS còn mới', () => {
    const plan = planAutoAssignments(
      [created('SPX1')],
      [
        makeShipper('S_FAR', { lastLat: 10.85, lastLng: 106.75, lastLocationAt: new Date(NOW.getTime() - 60_000) }),
        makeShipper('S_NEAR', { lastLat: 10.7765, lastLng: 106.7005, lastLocationAt: new Date(NOW.getTime() - 60_000) }),
      ],
      HUBS,
      { now: NOW },
    );
    expect(plan[0].shipperCode).toBe('S_NEAR');
    expect(plan[0].distanceFrom).toBe('GPS');
    expect(plan[0].distanceKm).toBeLessThan(0.1);
  });

  it('GPS quá 30 phút thì tính khoảng cách từ bưu cục', () => {
    const plan = planAutoAssignments(
      [created('SPX1')],
      [makeShipper('S1', { lastLat: 10.85, lastLng: 106.75, lastLocationAt: new Date(NOW.getTime() - 2 * 3600_000) })],
      HUBS,
      { now: NOW },
    );
    expect(plan[0].distanceFrom).toBe('HUB');
    expect(plan[0].distanceKm).toBeLessThan(0.2);
  });

  it('chia đều nhiều đơn trong cùng một lượt (tính cả đơn vừa gán)', () => {
    const orders = ['SPX1', 'SPX2', 'SPX3', 'SPX4'].map((c, i) =>
      created(c, { createdAt: new Date(NOW.getTime() + i * 1000) }));
    const plan = planAutoAssignments(orders, [makeShipper('A'), makeShipper('B')], HUBS, { now: NOW });
    const counts = plan.reduce<Record<string, number>>((m, p) => ({ ...m, [p.shipperCode!]: (m[p.shipperCode!] || 0) + 1 }), {});
    expect(counts).toEqual({ A: 2, B: 2 });
    expect(plan.map((p) => p.trackingCode)).toEqual(['SPX1', 'SPX2', 'SPX3', 'SPX4']);
  });

  it('không vượt giới hạn đơn và nêu lý do khi không gán được', () => {
    const plan = planAutoAssignments(
      [created('SPX1'), created('SPX2', { hubCode: 'HUB-TD' }), created('SPX3', { hubCode: 'HUB-XX' })],
      [makeShipper('FULL', { activeOrdersCount: 5 }), makeShipper('TD_OFF', { hubCode: 'HUB-TD', isOnline: false })],
      HUBS,
      { now: NOW, maxActiveOrders: 5 },
    );
    expect(plan.every((p) => p.shipperCode === null)).toBe(true);
    expect(plan.find((p) => p.trackingCode === 'SPX1')!.reason).toContain('tối đa 5 đơn');
    expect(plan.find((p) => p.trackingCode === 'SPX2')!.reason).toContain('Không có tài xế ONLINE tại HUB-TD');
    expect(plan.find((p) => p.trackingCode === 'SPX3')!.reason).toContain('chưa có tài xế');
  });
});
