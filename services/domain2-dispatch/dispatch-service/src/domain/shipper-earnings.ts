/**
 * UC23: Biểu thu nhập của Shipper (VNĐ).
 * - Lấy hàng thành công: 2.000đ / đơn
 * - Giao thành công: 8.000đ + 10% cước vận chuyển (làm tròn tới 100đ)
 * - Giao thất bại (đã đi giao): 3.000đ hỗ trợ chi phí chuyến đi
 */
export const EARNING_RULES = {
  PICKUP_FLAT: 2_000,
  DELIVERY_FLAT: 8_000,
  DELIVERY_FEE_PERCENT: 10,
  FAILED_FLAT: 3_000,
} as const;

export type DeliveryAction = 'PICKED_UP' | 'DELIVERED' | 'FAILED';

export function computeEarning(action: DeliveryAction, shippingFee: number): number {
  switch (action) {
    case 'PICKED_UP':
      return EARNING_RULES.PICKUP_FLAT;
    case 'DELIVERED': {
      const percentPart = (Number(shippingFee || 0) * EARNING_RULES.DELIVERY_FEE_PERCENT) / 100;
      return EARNING_RULES.DELIVERY_FLAT + Math.round(percentPart / 100) * 100;
    }
    case 'FAILED':
      return EARNING_RULES.FAILED_FLAT;
    default:
      return 0;
  }
}

/** Ngày theo giờ Việt Nam (UTC+7) dạng YYYY-MM-DD. */
export function vnDateKey(date: Date): string {
  const shifted = new Date(date.getTime() + 7 * 3600 * 1000);
  return shifted.toISOString().slice(0, 10);
}

/** Danh sách các ngày (giờ VN) từ (hôm nay - days + 1) tới hôm nay. */
export function lastNDaysVn(days: number, now = new Date()): string[] {
  const keys: string[] = [];
  for (let i = days - 1; i >= 0; i--) {
    keys.push(vnDateKey(new Date(now.getTime() - i * 24 * 3600 * 1000)));
  }
  return keys;
}

/** Thời điểm 00:00 giờ VN của ngày đầu tiên trong khoảng thống kê (dạng UTC Date). */
export function startOfVnDay(dateKey: string): Date {
  return new Date(`${dateKey}T00:00:00+07:00`);
}
