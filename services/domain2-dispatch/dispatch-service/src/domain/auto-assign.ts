import { approximateCoordinates, GeoPoint, haversineKm, round2 } from './geo';

/**
 * UC26 (mở rộng) – Gợi ý / tự động gán đơn CREATED cho tài xế.
 *
 * Quy tắc chọn tài xế cho từng đơn (đơn tạo trước được xét trước):
 *   1. Chỉ xét tài xế đang ONLINE, thuộc đúng bưu cục của đơn và chưa vượt giới hạn đơn đang giữ.
 *   2. Ưu tiên tài xế đang giữ ít đơn nhất (cân bằng tải) – tính cả các đơn vừa được gán trong cùng lượt.
 *   3. Bằng tải thì chọn người gần điểm lấy hàng nhất (vị trí GPS gần đây, nếu không có thì vị trí bưu cục),
 *      tính theo đường bộ; không lấy được đường bộ thì dùng đường chim bay.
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
  /** Vị trí dùng để tính khoảng cách: GPS gần đây hay bưu cục. */
  distanceFrom: 'GPS' | 'HUB' | null;
  distanceSource: 'ROAD' | 'STRAIGHT_LINE' | null;
  reason: string;
}

/** Quãng đường bộ (km) từ tài xế tới điểm lấy hàng; null khi không có. */
export type RoadDistanceLookup = (from: GeoPoint, to: GeoPoint) => number | null;

export interface AutoAssignOptions {
  roadKm?: RoadDistanceLookup;
  maxActiveOrders?: number;
  now?: Date;
}

export function planAutoAssignments(
  orders: AutoAssignOrder[],
  shippers: AutoAssignShipper[],
  hubs: AutoAssignHub[],
  options: AutoAssignOptions = {},
): PlannedAssignment[] {
  const maxActive = options.maxActiveOrders ?? DEFAULT_MAX_ACTIVE_ORDERS;
  const now = (options.now ?? new Date()).getTime();
  const hubPoint = new Map(hubs.map((h) => [h.hubCode, { lat: Number(h.lat), lng: Number(h.lng) }]));
  const load = new Map(shippers.map((s) => [s.shipperCode, Math.max(0, Number(s.activeOrdersCount || 0))]));

  const sorted = [...orders].sort((a, b) => toTime(a.createdAt) - toTime(b.createdAt) || a.trackingCode.localeCompare(b.trackingCode));

  return sorted.map((order) => {
    const pickup = pickupPoint(order);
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
        distanceSource: null,
        reason: sameHub.length === 0
          ? `Bưu cục ${order.hubCode} chưa có tài xế`
          : online.length === 0
            ? `Không có tài xế ONLINE tại ${order.hubCode}`
            : `Tất cả tài xế ONLINE tại ${order.hubCode} đã giữ tối đa ${maxActive} đơn`,
      };
    }

    const origins = available.map((s) => shipperPoint(s, hubPoint.get(s.hubCode), now));
    const roadKm = origins.map((o) => (o && options.roadKm ? options.roadKm(o.point, pickup) : null));
    // Không so km đường bộ của người này với km chim bay của người kia: thiếu một người thì cả đơn dùng chim bay.
    const byRoad = origins.every((o, i) => !o || roadKm[i] !== null);
    const scored = available.map((s, i) => {
      const origin = origins[i];
      return {
        shipper: s,
        load: load.get(s.shipperCode) ?? 0,
        distanceKm: !origin ? Number.POSITIVE_INFINITY : byRoad ? roadKm[i]! : haversineKm(origin.point, pickup),
        from: origin?.from ?? null,
      };
    });
    scored.sort((a, b) => a.load - b.load || a.distanceKm - b.distanceKm || a.shipper.shipperCode.localeCompare(b.shipper.shipperCode));
    const best = scored[0];
    load.set(best.shipper.shipperCode, best.load + 1);

    const distanceKm = Number.isFinite(best.distanceKm) ? round2(best.distanceKm) : null;
    const where = distanceKm === null
      ? 'chưa rõ vị trí'
      : `cách điểm lấy ${distanceKm.toLocaleString('vi-VN')} km ${byRoad ? 'đường bộ' : 'đường chim bay'} (${best.from === 'GPS' ? 'theo GPS' : 'tính từ bưu cục'})`;
    return {
      trackingCode: order.trackingCode,
      hubCode: order.hubCode,
      shipperCode: best.shipper.shipperCode,
      shipperName: best.shipper.fullName,
      loadBefore: best.load,
      distanceKm,
      distanceFrom: best.from,
      distanceSource: distanceKm === null ? null : byRoad ? 'ROAD' : 'STRAIGHT_LINE',
      reason: `Cùng ${order.hubCode}, đang giữ ${best.load} đơn, ${where}`,
    };
  });
}

/**
 * Các điểm cần hỏi quãng đường bộ. Điểm của cùng một bưu cục luôn nằm chung nhóm (không gán chéo bưu cục);
 * nhiều bưu cục được ghép vào một nhóm miễn không quá maxPoints, để gọi máy chủ bản đồ ít lần nhất.
 */
export function roadPointGroups(
  orders: AutoAssignOrder[],
  shippers: AutoAssignShipper[],
  hubs: AutoAssignHub[],
  maxPoints: number,
  nowDate: Date = new Date(),
): GeoPoint[][] {
  const now = nowDate.getTime();
  const groups: Map<string, GeoPoint>[] = [];
  for (const hubCode of new Set(orders.map((o) => o.hubCode))) {
    const hub = hubs.find((h) => h.hubCode === hubCode);
    const hubPoint = hub && { lat: Number(hub.lat), lng: Number(hub.lng) };
    const origins = shippers
      .filter((s) => s.hubCode === hubCode && s.isOnline)
      .map((s) => shipperPoint(s, hubPoint, now)?.point)
      .filter((p): p is GeoPoint => !!p);
    if (origins.length === 0) continue;
    const points = [...origins, ...orders.filter((o) => o.hubCode === hubCode).map(pickupPoint)];
    const byKey = new Map(points.map((p) => [pointKey(p), p] as const));
    const fit = groups.find((g) => new Set([...g.keys(), ...byKey.keys()]).size <= maxPoints);
    if (fit) byKey.forEach((p, key) => fit.set(key, p));
    else groups.push(byKey);
  }
  return groups.map((g) => [...g.values()]);
}

/** 4 chữ số thập phân (~11 m), cùng độ chính xác với tọa độ gửi đi hỏi đường. */
export function pointKey(p: GeoPoint): string {
  return `${p.lat.toFixed(4)},${p.lng.toFixed(4)}`;
}

function pickupPoint(order: AutoAssignOrder): GeoPoint {
  if (isNum(order.senderLat) && isNum(order.senderLng)) {
    return { lat: Number(order.senderLat), lng: Number(order.senderLng) };
  }
  return approximateCoordinates(order.senderDistrict || 'Quận 1', order.senderAddress || '');
}

function shipperPoint(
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

function toTime(v: Date | string | null | undefined): number {
  if (!v) return 0;
  const t = new Date(v).getTime();
  return Number.isFinite(t) ? t : 0;
}

function isNum(v: unknown): boolean {
  return v !== null && v !== undefined && v !== '' && Number.isFinite(Number(v));
}
