import { Repository } from 'typeorm';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { geocodeAddress, geocodingEnabled } from './geocoding-client';

/**
 * Bổ sung tọa độ thật cho đơn (chạy nền, không chặn luồng tạo đơn / xem lộ trình).
 * Đơn mới được lưu ngay với tọa độ xấp xỉ; khi Geocoding Service trả về EXACT thì cập nhật lại.
 */
const RETRY_AFTER_MS = 10 * 60 * 1000;
const inFlight = new Set<string>();
const lastAttempt = new Map<string, number>();

export function needsEnrichment(o: DispatchOrderEntity): boolean {
  return o.senderGeoAccuracy !== 'EXACT' || o.receiverGeoAccuracy !== 'EXACT';
}

/** Gọi không await: tự bỏ qua nếu đang chạy hoặc vừa thử gần đây. */
export function scheduleEnrichment(repo: Repository<DispatchOrderEntity>, trackingCode: string): void {
  if (!geocodingEnabled() || inFlight.has(trackingCode)) return;
  const last = lastAttempt.get(trackingCode);
  if (last && Date.now() - last < RETRY_AFTER_MS) return;
  inFlight.add(trackingCode);
  lastAttempt.set(trackingCode, Date.now());
  void enrich(repo, trackingCode)
    .catch((err) => console.warn(`[geocoding] ${trackingCode}: ${err?.message || err}`))
    .finally(() => inFlight.delete(trackingCode));
}

async function enrich(repo: Repository<DispatchOrderEntity>, trackingCode: string): Promise<void> {
  const order = await repo.findOneBy({ trackingCode });
  if (!order) return;
  const changes: Partial<DispatchOrderEntity> = {};

  if (order.senderGeoAccuracy !== 'EXACT') {
    const r = await geocodeAddress(order.senderAddress, order.senderDistrict);
    if (r?.accuracy === 'EXACT') {
      Object.assign(changes, { senderLat: r.lat, senderLng: r.lng, senderGeoAccuracy: 'EXACT' });
    }
  }
  if (order.receiverGeoAccuracy !== 'EXACT') {
    const r = await geocodeAddress(order.receiverAddress, order.receiverDistrict);
    if (r?.accuracy === 'EXACT') {
      Object.assign(changes, { receiverLat: r.lat, receiverLng: r.lng, receiverGeoAccuracy: 'EXACT' });
    }
  }
  if (Object.keys(changes).length) {
    await repo.update({ trackingCode }, changes);
    console.log(`[geocoding] ${trackingCode}: đã cập nhật tọa độ thật (${Object.keys(changes).filter((k) => k.endsWith('Accuracy')).join(', ')})`);
  }
}

/** Chỉ dùng trong kiểm thử. */
export function resetEnrichmentState(): void {
  inFlight.clear();
  lastAttempt.clear();
}
