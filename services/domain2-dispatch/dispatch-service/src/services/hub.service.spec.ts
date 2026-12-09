import { HubService } from './hub.service';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { HubEntity } from '../entities/hub.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { makeOrder, makeShipper } from '../testing/fixtures';

function build() {
  const hubRepo = new InMemoryRepository<HubEntity>('hubCode');
  const shipperRepo = new InMemoryRepository<ShipperEntity>('shipperCode');
  const orderRepo = new InMemoryRepository<DispatchOrderEntity>('trackingCode');
  const service = new HubService(hubRepo as any, shipperRepo as any, orderRepo as any);
  return { service, hubRepo, shipperRepo, orderRepo };
}

const hubInput = {
  hubCode: 'HUB-Q7',
  hubName: 'Bưu cục Quận 7',
  district: 'Quận 7',
  address: '25 Nguyễn Thị Thập',
  lat: 10.734,
  lng: 106.7218,
};

describe('UC25 – HubService', () => {
  it('creates a hub and rejects a duplicate code', async () => {
    const { service } = build();
    const created = await service.createHub({ ...hubInput, hubCode: 'hub-q7' } as any);
    expect(created.hubCode).toBe('HUB-Q7');
    await expect(service.createHub(hubInput as any)).rejects.toMatchObject({
      response: { errorCode: 'ERR_HUB_EXISTS' },
    });
  });

  it('updates hub details', async () => {
    const { service } = build();
    await service.createHub(hubInput as any);
    const updated = await service.updateHub('HUB-Q7', { ...hubInput, hubName: 'Bưu cục Phú Mỹ Hưng' } as any);
    expect(updated.hubName).toBe('Bưu cục Phú Mỹ Hưng');
    await expect(service.updateHub('HUB-NONE', hubInput as any)).rejects.toMatchObject({
      response: { errorCode: 'ERR_HUB_NOT_FOUND' },
    });
  });

  it('blocks deleting a hub that still has shippers or active orders, allows an empty one', async () => {
    const { service, shipperRepo, orderRepo, hubRepo } = build();
    await service.createHub(hubInput as any);
    await service.createHub({ ...hubInput, hubCode: 'HUB-EMPTY' } as any);
    await shipperRepo.save(makeShipper('SHIPPER_09', { hubCode: 'HUB-Q7' }));
    await orderRepo.save(makeOrder('SPX1', 'IN_TRANSIT', null, { hubCode: 'HUB-Q7' }));
    await orderRepo.save(makeOrder('SPX2', 'DELIVERED', null, { hubCode: 'HUB-EMPTY' }));

    await expect(service.deleteHub('HUB-Q7')).rejects.toMatchObject({
      response: { errorCode: 'ERR_HUB_IN_USE' },
    });
    expect(await service.deleteHub('HUB-EMPTY')).toEqual({ deleted: true, hubCode: 'HUB-EMPTY' });
    expect(await hubRepo.findOneBy({ hubCode: 'HUB-EMPTY' })).toBeNull();
  });

  it('lists hubs with shipper and active-order statistics', async () => {
    const { service, shipperRepo, orderRepo } = build();
    await service.createHub(hubInput as any);
    await shipperRepo.save(makeShipper('S1', { hubCode: 'HUB-Q7', isOnline: true }));
    await shipperRepo.save(makeShipper('S2', { hubCode: 'HUB-Q7', isOnline: false }));
    await orderRepo.save(makeOrder('SPX1', 'CREATED', null, { hubCode: 'HUB-Q7' }));
    await orderRepo.save(makeOrder('SPX2', 'CANCELLED', null, { hubCode: 'HUB-Q7' }));
    const [hub] = await service.listHubsWithStats();
    expect(hub).toMatchObject({ shipperCount: 2, onlineShippers: 1, activeOrders: 1 });
  });

  it('transfers an idle shipper but refuses a busy one', async () => {
    const { service, shipperRepo } = build();
    await service.createHub(hubInput as any);
    await shipperRepo.save(makeShipper('IDLE', { activeOrdersCount: 0 }));
    await shipperRepo.save(makeShipper('BUSY', { activeOrdersCount: 2 }));
    const moved = await service.updateShipper('IDLE', { hubCode: 'HUB-Q7', vehiclePlate: '59x1-123.45' });
    expect(moved.hubCode).toBe('HUB-Q7');
    expect(moved.vehiclePlate).toBe('59X1-123.45');
    await expect(service.updateShipper('BUSY', { hubCode: 'HUB-Q7' })).rejects.toMatchObject({
      response: { errorCode: 'ERR_SHIPPER_BUSY' },
    });
  });

  it('creates the dispatch profile of a newly approved shipper (fallback hub when unknown)', async () => {
    const { service, hubRepo } = build();
    await hubRepo.save({ hubCode: 'HUB-Q1' } as HubEntity);
    await service.createHub(hubInput as any);
    const s1 = await service.syncApprovedShipper({ shipperCode: 'SHIP_028', fullName: 'Tài xế mới', hubCode: 'HUB-Q7' });
    expect(s1).toMatchObject({ shipperCode: 'SHIP_028', hubCode: 'HUB-Q7', isOnline: false });
    const s2 = await service.syncApprovedShipper({ shipperCode: 'SHIP_029', fullName: 'Tài xế B', hubCode: 'HUB-XX' });
    expect(s2.hubCode).toBe('HUB-Q1');
  });
});
