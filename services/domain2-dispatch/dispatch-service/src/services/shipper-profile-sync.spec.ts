import { HubService } from './hub.service';
import { DispatchService } from './dispatch.service';
import { decodeHeaderName } from './shipper-profile-sync';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { fakeMessaging, makeOrder, makeShipper } from '../testing/fixtures';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { HubEntity } from '../entities/hub.entity';
import { DeliveryLogEntity } from '../entities/delivery-log.entity';

function build() {
  const orderRepo = new InMemoryRepository<DispatchOrderEntity>('trackingCode');
  const shipperRepo = new InMemoryRepository<ShipperEntity>('shipperCode');
  const hubRepo = new InMemoryRepository<HubEntity>('hubCode');
  const hub = new HubService(hubRepo as any, shipperRepo as any, orderRepo as any);
  const dispatch = new DispatchService(
    orderRepo as any, shipperRepo as any, hubRepo as any, fakeMessaging() as any,
    new InMemoryRepository<DeliveryLogEntity>('id', true) as any,
  );
  shipperRepo.rows.push(makeShipper('SHIP_238', { fullName: 'Tên Cũ', phone: '0911000238' }));
  orderRepo.rows.push(
    makeOrder('SPX_ACTIVE', 'OUT_FOR_DELIVERY', 'SHIP_238', { assignedShipperName: 'Tên Cũ' }),
    makeOrder('SPX_WAIT', 'WAITING_FOR_PICKUP', 'SHIP_238', { assignedShipperName: 'Tên Cũ' }),
    makeOrder('SPX_DONE', 'DELIVERED', 'SHIP_238', { assignedShipperName: 'Tên Cũ' }),
    makeOrder('SPX_OTHER', 'OUT_FOR_DELIVERY', 'SHIPPER_01', { assignedShipperName: 'Nguyễn Văn Tài' }),
  );
  const nameOf = (code: string) => orderRepo.rows.find((o) => o.trackingCode === code)!.assignedShipperName;
  return { hub, dispatch, shipperRepo, nameOf };
}

describe('UC04 → Dispatch: đồng bộ hồ sơ tài xế', () => {
  it('đổi tên trong danh bạ và trên đơn đang xử lý, giữ nguyên đơn đã giao và đơn của tài xế khác', async () => {
    const { hub, shipperRepo, nameOf } = build();
    const res = await hub.syncShipperProfile('SHIP_238', { fullName: '  Tài Xế Tên Mới ', phone: '0911999238' });
    expect(res).toEqual({ shipperCode: 'SHIP_238', fullName: 'Tài Xế Tên Mới', updated: true, ordersUpdated: 2 });
    expect(shipperRepo.rows[0]).toMatchObject({ fullName: 'Tài Xế Tên Mới', phone: '0911999238' });
    expect(nameOf('SPX_ACTIVE')).toBe('Tài Xế Tên Mới');
    expect(nameOf('SPX_WAIT')).toBe('Tài Xế Tên Mới');
    expect(nameOf('SPX_DONE')).toBe('Tên Cũ');
    expect(nameOf('SPX_OTHER')).toBe('Nguyễn Văn Tài');
  });

  it('gọi lặp lại không đổi gì; tài xế chưa có trong Dispatch (chưa duyệt) thì bỏ qua', async () => {
    const { hub } = build();
    await hub.syncShipperProfile('SHIP_238', { fullName: 'Tài Xế Tên Mới' });
    const again = await hub.syncShipperProfile('SHIP_238', { fullName: 'Tài Xế Tên Mới' });
    expect(again).toMatchObject({ updated: false, ordersUpdated: 0 });
    const unknown = await hub.syncShipperProfile('SHIP_999', { fullName: 'Ai Đó' });
    expect(unknown).toEqual({ shipperCode: 'SHIP_999', fullName: null, updated: false, ordersUpdated: 0 });
  });

  it('tự đồng bộ từ header X-User-Name (JWT mới) khi tài xế mở ứng dụng, kể cả khi lệnh nội bộ bị lỡ', async () => {
    const { dispatch, nameOf } = build();
    // Gateway mã hóa bằng URLEncoder của Java: khoảng trắng thành '+'
    const header = encodeURIComponent('Tài Xế Tên Mới').replace(/%20/g, '+');
    const profile = await dispatch.getOrCreateShipperProfile('SHIP_238', header);
    expect(profile.fullName).toBe('Tài Xế Tên Mới');
    expect(nameOf('SPX_ACTIVE')).toBe('Tài Xế Tên Mới');
    // Không có header -> giữ nguyên
    const same = await dispatch.getOrCreateShipperProfile('SHIP_238');
    expect(same.fullName).toBe('Tài Xế Tên Mới');
  });

  it('giải mã header an toàn', () => {
    expect(decodeHeaderName('Nguy%E1%BB%85n+V%C4%83n+T%C3%A0i')).toBe('Nguyễn Văn Tài');
    expect(decodeHeaderName('A%2BB')).toBe('A+B');
    expect(decodeHeaderName('%E0%A4%A')).toBe('%E0%A4%A');
    expect(decodeHeaderName(undefined)).toBeUndefined();
  });
});
