import { In, Repository } from 'typeorm';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { ShipperEntity } from '../entities/shipper.entity';
import { WAYBILL_STATUS } from '../domain/waybill-state-machine';

/** Đơn còn đang xử lý: đổi tên tài xế trên các đơn này; đơn đã kết thúc giữ tên tại thời điểm giao. */
export const ACTIVE_ASSIGNED_STATUSES = [
  WAYBILL_STATUS.WAITING_FOR_PICKUP,
  WAYBILL_STATUS.PICKED_UP,
  WAYBILL_STATUS.IN_TRANSIT,
  WAYBILL_STATUS.OUT_FOR_DELIVERY,
  WAYBILL_STATUS.FAILED,
];

export interface ShipperProfileSyncResult {
  shipperCode: string;
  fullName: string | null;
  updated: boolean;
  ordersUpdated: number;
}

/**
 * UC04 → Dispatch: User Service là nguồn gốc của họ tên / SĐT tài xế.
 * Cập nhật danh bạ tài xế của Dispatch và tên tài xế trên các đơn đang xử lý.
 * Không làm gì nếu dữ liệu không đổi (gọi lặp lại an toàn).
 */
export async function applyShipperProfile(
  shipperRepo: Repository<ShipperEntity>,
  orderRepo: Repository<DispatchOrderEntity>,
  shipper: ShipperEntity,
  fullName?: string | null,
  phone?: string | null,
): Promise<ShipperProfileSyncResult> {
  const name = (fullName || '').trim();
  const newPhone = (phone || '').trim();
  const nameChanged = name.length >= 2 && name !== shipper.fullName;
  const phoneChanged = newPhone.length > 0 && newPhone !== shipper.phone;
  if (!nameChanged && !phoneChanged) {
    return { shipperCode: shipper.shipperCode, fullName: shipper.fullName, updated: false, ordersUpdated: 0 };
  }
  if (nameChanged) shipper.fullName = name;
  if (phoneChanged) shipper.phone = newPhone;
  const saved = await shipperRepo.save(shipper);

  let ordersUpdated = 0;
  if (nameChanged) {
    const orders = await orderRepo.find({
      where: { assignedShipperCode: shipper.shipperCode, orderStatus: In(ACTIVE_ASSIGNED_STATUSES) },
    });
    for (const order of orders) {
      if (order.assignedShipperName === name) continue;
      order.assignedShipperName = name;
      await orderRepo.save(order);
      ordersUpdated++;
    }
  }
  return { shipperCode: saved.shipperCode, fullName: saved.fullName, updated: true, ordersUpdated };
}

/** Header X-User-Name do Gateway gửi được mã hóa URL; chuỗi lỗi mã hóa thì dùng nguyên văn. */
export function decodeHeaderName(raw?: string | null): string | undefined {
  if (!raw) return undefined;
  try {
    return decodeURIComponent(raw.replace(/\+/g, ' '));
  } catch {
    return raw;
  }
}
