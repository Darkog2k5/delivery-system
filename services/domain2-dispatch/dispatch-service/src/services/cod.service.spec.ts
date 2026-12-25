import { CodService } from './cod.service';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { CodRemittanceEntity } from '../entities/cod-remittance.entity';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { fakeMessaging, makeOrder, makeShipper } from '../testing/fixtures';

async function build() {
  const remittanceRepo = new InMemoryRepository<CodRemittanceEntity>('remittanceCode');
  const orderRepo = new InMemoryRepository<DispatchOrderEntity>('trackingCode');
  const shipperRepo = new InMemoryRepository<ShipperEntity>('shipperCode');
  const messaging = fakeMessaging();
  const service = new CodService(remittanceRepo as any, orderRepo as any, shipperRepo as any, messaging as any);
  await shipperRepo.save(makeShipper('SHIPPER_01', { codHolding: 450000 }));
  await orderRepo.save(makeOrder('SPX1', 'DELIVERED', 'SHIPPER_01', { codAmount: 300000, codCollected: true }));
  await orderRepo.save(makeOrder('SPX2', 'DELIVERED', 'SHIPPER_01', { codAmount: 150000, codCollected: true }));
  // không tính: COD = 0, chưa giao, của tài xế khác
  await orderRepo.save(makeOrder('SPX3', 'DELIVERED', 'SHIPPER_01', { codAmount: 0, codCollected: true }));
  await orderRepo.save(makeOrder('SPX4', 'OUT_FOR_DELIVERY', 'SHIPPER_01', { codAmount: 999000 }));
  await orderRepo.save(makeOrder('SPX5', 'DELIVERED', 'SHIPPER_02', { codAmount: 500000, codCollected: true }));
  return { service, remittanceRepo, orderRepo, shipperRepo, messaging };
}

describe('UC22 – CodService', () => {
  it('summarises COD the shipper must remit', async () => {
    const { service } = await build();
    const overview = await service.getShipperCodOverview('SHIPPER_01');
    expect(overview.pendingAmount).toBe(450000);
    expect(overview.pendingOrders.map((o) => o.trackingCode).sort()).toEqual(['SPX1', 'SPX2']);
  });

  it('submits one remittance per shift and blocks a second pending one', async () => {
    const { service, orderRepo } = await build();
    const r = await service.submitRemittance('SHIPPER_01', { note: 'Ca chiều' });
    expect(r).toMatchObject({ amount: 450000, orderCount: 2, status: 'SUBMITTED' });
    expect(r.remittanceCode).toMatch(/^COD\d{8}-\d{3}$/);
    expect((await orderRepo.findOneBy({ trackingCode: 'SPX1' }))!.remittanceCode).toBe(r.remittanceCode);
    const overview = await service.getShipperCodOverview('SHIPPER_01');
    expect(Array.isArray(overview.activeRemittance?.trackingCodes)).toBe(true);
    expect([...(overview.activeRemittance?.trackingCodes || [])].sort()).toEqual(['SPX1', 'SPX2']);
    await expect(service.submitRemittance('SHIPPER_01', {})).rejects.toMatchObject({
      response: { errorCode: 'ERR_REMITTANCE_PENDING' },
    });
  });

  it('refuses an empty remittance', async () => {
    const { service, shipperRepo } = await build();
    await shipperRepo.save(makeShipper('SHIPPER_03'));
    await expect(service.submitRemittance('SHIPPER_03', {})).rejects.toMatchObject({
      response: { errorCode: 'ERR_NO_COD_TO_REMIT' },
    });
  });

  it('rejects confirmation when the received cash does not match', async () => {
    const { service } = await build();
    const r = await service.submitRemittance('SHIPPER_01', {});
    await expect(
      service.confirmRemittance(r.remittanceCode, { receivedAmount: 400000 }, 'ADMIN_01'),
    ).rejects.toMatchObject({ response: { errorCode: 'ERR_COD_AMOUNT_MISMATCH' } });
  });

  it('confirms: reduces cash held, marks orders remitted, emits dispatch.cod.remitted', async () => {
    const { service, orderRepo, shipperRepo, messaging } = await build();
    const r = await service.submitRemittance('SHIPPER_01', {});
    const done = await service.confirmRemittance(r.remittanceCode, { receivedAmount: 450000 }, 'ADMIN_01');
    expect(done).toMatchObject({ status: 'CONFIRMED', reviewedBy: 'ADMIN_01' });
    expect((await shipperRepo.findOneBy({ shipperCode: 'SHIPPER_01' }))!.codHolding).toBe(0);
    expect((await orderRepo.findOneBy({ trackingCode: 'SPX2' }))!.codRemitted).toBe(true);
    expect(messaging.codEvents[0].amount).toBe(450000);
    expect([...messaging.codEvents[0].trackingCodes].sort()).toEqual(['SPX1', 'SPX2']);
    expect(messaging.notifications[0].targetUserCode).toBe('SHIPPER_01');
    await expect(
      service.confirmRemittance(r.remittanceCode, { receivedAmount: 450000 }, 'ADMIN_01'),
    ).rejects.toMatchObject({ response: { errorCode: 'ERR_REMITTANCE_ALREADY_REVIEWED' } });
  });

  it('rejecting releases the orders so the shipper can remit again', async () => {
    const { service, orderRepo } = await build();
    const r = await service.submitRemittance('SHIPPER_01', {});
    const rejected = await service.rejectRemittance(r.remittanceCode, { note: 'Thiếu tiền' }, 'ADMIN_01');
    expect(rejected.status).toBe('REJECTED');
    expect((await orderRepo.findOneBy({ trackingCode: 'SPX1' }))!.remittanceCode).toBeNull();
    const again = await service.submitRemittance('SHIPPER_01', {});
    expect(again.amount).toBe(450000);
  });
});
