import { optimizeRouteByDeadline, parseEtaDeadline } from './route-deadline';
import { planAutoAssignments } from './auto-assign';

describe('ETA deadline priorities with OSRM routing', () => {
  it('visits an urgent far stop before a nearby stop and retains directed road costs within groups', () => {
    const matrix = [[0, 1, 100, 80], [9, 0, 10, 1], [70, 40, 0, 2], [60, 1, 30, 0]];
    expect(optimizeRouteByDeadline(matrix, ['2027-01-04', '2027-01-03', '2027-01-04']))
      .toEqual([1, 2, 0]);
    expect(optimizeRouteByDeadline(matrix, [null, '2027-01-03', null])).toEqual([1, 2, 0]);
    expect(parseEtaDeadline('2027-01-03')?.toISOString()).toBe('2027-01-03T16:59:59.000Z');
  });

  it('assigns a newer urgent order first when only one shipper slot is available', () => {
    const items = planAutoAssignments([
      { trackingCode: 'OLD', hubCode: 'H', createdAt: '2027-01-01', estimatedDeliveryTo: '2027-01-05' },
      { trackingCode: 'URGENT', hubCode: 'H', createdAt: '2027-01-02', estimatedDeliveryTo: '2027-01-03' },
    ], [{ shipperCode: 'S', fullName: 'S', hubCode: 'H', isOnline: true, activeOrdersCount: 0 }],
    [{ hubCode: 'H', lat: 10.77, lng: 106.7 }], { maxActiveOrders: 1 });
    expect(items[0]).toMatchObject({ trackingCode: 'URGENT', shipperCode: 'S' });
    expect(items[1]).toMatchObject({ trackingCode: 'OLD', shipperCode: null });
  });
});
