import { DispatchController } from '../controllers/dispatch.controller';
import { DispatchService } from './dispatch.service';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { fakeMessaging, makeOrder, makeShipper } from '../testing/fixtures';

function build() {
  const orders = new InMemoryRepository<any>('trackingCode');
  const shippers = new InMemoryRepository<any>('shipperCode');
  const hubs = new InMemoryRepository<any>('hubCode');
  const messaging = fakeMessaging();
  const service = new DispatchService(orders as any, shippers as any, hubs as any,
    messaging as any, new InMemoryRepository<any>('id', true) as any);
  return { orders, shippers, service, messaging };
}

it('rejects COD delivery without explicit confirmation and leaves order unchanged', async () => {
  const { service, orders, shippers } = build();
  await shippers.save(makeShipper('S'));
  await orders.save(makeOrder('COD', 'OUT_FOR_DELIVERY', 'S', { codAmount: 450000 }));
  await expect(service.confirmDelivery('COD', {}, 'S')).rejects.toThrow('COD');
  await expect(service.confirmDelivery('COD', { codCollected: false }, 'S')).rejects.toThrow('COD');
  expect((await orders.findOneBy({ trackingCode: 'COD' })).orderStatus).toBe('OUT_FOR_DELIVERY');
  await service.confirmDelivery('COD', { codCollected: true }, 'S');
  expect((await orders.findOneBy({ trackingCode: 'COD' })).orderStatus).toBe('DELIVERED');
});

it('synchronizes the revised ETA without changing shipment status', async () => {
  const { service, orders } = build();
  await orders.save(makeOrder('ETA', 'FAILED', 'S'));
  await service.handleEtaRecalculatedEvent({ trackingCode: 'ETA', estimatedDeliveryFrom: '2027-01-03',
    estimatedDeliveryTo: '2027-01-04', routeType: 'INTRA_PROVINCE' });
  expect(await orders.findOneBy({ trackingCode: 'ETA' })).toMatchObject({
    orderStatus: 'FAILED', estimatedDeliveryTo: '2027-01-04',
  });
});

it('allows only admin to use the manual status endpoint', () => {
  const controller = Object.create(DispatchController.prototype);
  controller.dispatchService = { updateStatusValidated: jest.fn(() => 'ok') };
  const request = { targetStatus: 'FAILED', reason: 'Absent' };
  expect(() => controller.updateStatus('T', request, 'S', 'ROLE_SHIPPER')).toThrow();
  expect(() => controller.updateStatus('T', request, 'S')).toThrow();
  expect(controller.dispatchService.updateStatusValidated).not.toHaveBeenCalled();
  expect(controller.updateStatus('T', request, 'A', 'ROLE_ADMIN')).toBe('ok');
});
