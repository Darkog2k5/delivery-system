import { parseEtaDeadline } from './route-deadline';
import { approximateCoordinates, GeoPoint, round2 } from './geo';

/**
 * UC26 (mở rộng) – Gợi ý / tự động gán đơn CREATED cho tài xế.
 *
 * Quy tắc chọn tài xế cho từng đơn (đơn tạo trước được xét trước):
 *   1. Chỉ xét tài xế đang ONLINE, thuộc đúng bưu cục của đơn và chưa vượt giới hạn đơn đang giữ.
 *   2. Ưu tiên tài xế đang giữ ít đơn nhất (cân bằng tải) – tính cả các đơn vừa được gán trong cùng lượt.
 *   3. Bằng tải thì chọn người có khoảng cách ĐƯỜNG BỘ THỰC TẾ (OSRM) gần điểm lấy hàng nhất
 *      (từ vị trí GPS gần đây, nếu không có thì từ vị trí bưu cục).
 * Không gán chéo bưu cục: đơn không có tài xế phù hợp được để lại cho Admin xử lý thủ công.
 */

export const DEFAULT_MAX_ACTIVE_ORDERS = 20;
/** Vị trí GPS cũ hơn mốc này coi như không còn tin cậy, dùng vị trí bưu cục thay thế. */
export const LOCATION_FRESH_MS = 30 * 60 * 1000;

export interface AutoAssignOrder {
  trackingCode: string;
  hubCode: string;
  senderDistrict?: string | null;
  senderAddress?: string | null;
  senderLat?: number | null;
  senderLng?: number | null;
  createdAt?: Date | string | null;
  estimatedDeliveryTo?: string | null;
}

export interface AutoAssignShipper {
  shipperCode: string;
  fullName: string;
  hubCode: string;
  isOnline: boolean;
  activeOrdersCount: number;
  lastLat?: number | null;
  lastLng?: number | null;
  lastLocationAt?: Date | string | null;
}

export interface AutoAssignHub {
  hubCode: string;
  lat: number;
  lng: number;
}

export interface PlannedAssignment {
  trackingCode: string;
  hubCode: string;
  shipperCode: string | null;
  shipperName: string | null;
  /** Số đơn tài xế đang giữ trước khi nhận đơn này. */
  loadBefore: number | null;
  distanceKm: number | null;
  /** Vị trí dùng để tính khoảng cách đường bộ OSRM: GPS gần đây hay bưu cục. */
  distanceFrom: 'GPS' | 'HUB' | null;
  reason: string;
}

export interface AutoAssignOptions {
  maxActiveOrders?: number;
  now?: Date;
  /** Khoảng cách đường bộ thực tế (km) từ OSRM, khóa `${shipperCode}|${trackingCode}`. */
  roadDistancesKm?: Map<string, number>;
}

export function roadDistanceKey(shipperCode: string, trackingCode: string): string {
  return `${shipperCode}|${trackingCode}`;
}

export function resolveOrderPickupPoint(order: AutoAssignOrder): GeoPoint {
  if (isNum(order.senderLat) && isNum(order.senderLng)) {
    return { lat: Number(order.senderLat), lng: Number(order.senderLng) };
  }
  return approximateCoordinates(order.senderDistrict || 'Quận 1', order.senderAddress || '');
}

export function resolveShipperOrigin(
  s: AutoAssignShipper,
  hub: GeoPoint | undefined,
  now: number,
): { point: GeoPoint; from: 'GPS' | 'HUB' } | null {
  const at = toTime(s.lastLocationAt);
  if (isNum(s.lastLat) && isNum(s.lastLng) && at > 0 && now - at <= LOCATION_FRESH_MS) {
    return { point: { lat: Number(s.lastLat), lng: Number(s.lastLng) }, from: 'GPS' };
  }
  return hub ? { point: hub, from: 'HUB' } : null;
}

export function planAutoAssignments(
  orders: AutoAssignOrder[],
  shippers: AutoAssignShipper[],
  hubs: AutoAssignHub[],
  options: AutoAssignOptions = {},
): PlannedAssignment[] {
  const maxActive = options.maxActiveOrders ?? DEFAULT_MAX_ACTIVE_ORDERS;
  const now = (options.now ?? new Date()).getTime();
  const roadDistances = options.roadDistancesKm;
  const hubPoint = new Map(hubs.map((h) => [h.hubCode, { lat: Number(h.lat), lng: Number(h.lng) }]));
  const load = new Map(shippers.map((s) => [s.shipperCode, Math.max(0, Number(s.activeOrdersCount || 0))]));

  const sorted = [...orders].sort((a, b) => (parseEtaDeadline(a.estimatedDeliveryTo)?.getTime() ?? Infinity)
    - (parseEtaDeadline(b.estimatedDeliveryTo)?.getTime() ?? Infinity)
    || toTime(a.createdAt) - toTime(b.createdAt) || a.trackingCode.localeCompare(b.trackingCode));

  return sorted.map((order) => {
    const sameHub = shippers.filter((s) => s.hubCode === order.hubCode);
    const online = sameHub.filter((s) => s.isOnline);
    const available = online.filter((s) => (load.get(s.shipperCode) ?? 0) < maxActive);

    if (available.length === 0) {
      return {
        trackingCode: order.trackingCode,
        hubCode: order.hubCode,
        shipperCode: null,
        shipperName: null,
        loadBefore: null,
        distanceKm: null,
        distanceFrom: null,
        reason: sameHub.length === 0
          ? `Bưu cục ${order.hubCode} chưa có tài xế`
          : online.length === 0
            ? `Không có tài xế ONLINE tại ${order.hubCode}`
            : `Tất cả tài xế ONLINE tại ${order.hubCode} đã giữ tối đa ${maxActive} đơn`,
      };
    }

    const scored = available.map((s) => {
      const origin = resolveShipperOrigin(s, hubPoint.get(s.hubCode), now);
      const km = roadDistances?.get(roadDistanceKey(s.shipperCode, order.trackingCode));
      return {
        shipper: s,
        load: load.get(s.shipperCode) ?? 0,
        distanceKm: km !== undefined && Number.isFinite(km) ? km : Number.POSITIVE_INFINITY,
        from: origin?.from ?? null,
      };
    });
    scored.sort((a, b) => a.load - b.load || a.distanceKm - b.distanceKm || a.shipper.shipperCode.localeCompare(b.shipper.shipperCode));
    const best = scored[0];
    load.set(best.shipper.shipperCode, best.load + 1);

    const distanceKm = Number.isFinite(best.distanceKm) ? round2(best.distanceKm) : null;
    const where = distanceKm === null
      ? 'chưa rõ khoảng cách đường bộ'
      : `cách điểm lấy ${distanceKm.toLocaleString('vi-VN')} km đường bộ OSRM (${best.from === 'GPS' ? 'theo GPS' : 'tính từ bưu cục'})`;
    return {
      trackingCode: order.trackingCode,
      hubCode: order.hubCode,
      shipperCode: best.shipper.shipperCode,
      shipperName: best.shipper.fullName,
      loadBefore: best.load,
      distanceKm,
      distanceFrom: best.from,
      reason: `Cùng ${order.hubCode}, đang giữ ${best.load} đơn, ${where}`
        + (order.estimatedDeliveryTo ? `; ưu tiên hạn giao ${order.estimatedDeliveryTo}` : ""),
    };
  });
}

function toTime(v: Date | string | null | undefined): number {
  if (!v) return 0;
  const t = new Date(v).getTime();
  return Number.isFinite(t) ? t : 0;
}

function isNum(v: unknown): boolean {
  return v !== null && v !== undefined && v !== '' && Number.isFinite(Number(v));
}
