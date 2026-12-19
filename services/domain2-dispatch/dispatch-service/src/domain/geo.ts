/**
 * UC19 / UC31: Tiện ích địa lý cho Miền Điều phối.
 * - Geocode mô phỏng: tọa độ trung tâm quận + độ lệch cố định sinh từ địa chỉ (cùng địa chỉ luôn ra cùng điểm).
 * - Khoảng cách Haversine, tối ưu lộ trình (láng giềng gần nhất + cải thiện 2-opt), link chỉ đường Google Maps.
 */

export interface GeoPoint {
  lat: number;
  lng: number;
}

/** Tọa độ trung tâm các quận được hỗ trợ (đồng bộ với LocationCatalog của Order Service). */
export const DISTRICT_CENTERS: Record<string, GeoPoint> = {
  'Quận 1': { lat: 10.7769, lng: 106.7009 },
  'TP. Thủ Đức': { lat: 10.8494, lng: 106.7537 },
  'Quận Tân Bình': { lat: 10.8014, lng: 106.6528 },
  'Quận Bình Thạnh': { lat: 10.8106, lng: 106.7091 },
  'Quận 3': { lat: 10.7844, lng: 106.6844 },
  'Quận 5': { lat: 10.754, lng: 106.6634 },
  'Quận 7': { lat: 10.734, lng: 106.7218 },
  'Quận 10': { lat: 10.7746, lng: 106.6675 },
  'Quận Gò Vấp': { lat: 10.8387, lng: 106.6653 },
  'Quận Phú Nhuận': { lat: 10.7992, lng: 106.6803 },
};

/** Giới hạn tọa độ lãnh thổ Việt Nam (dùng để chặn GPS/Hub nhập sai). */
export const VN_BOUNDS = { minLat: 8, maxLat: 24, minLng: 102, maxLng: 110 };

export function isInsideVietnam(lat: number, lng: number): boolean {
  return (
    Number.isFinite(lat) &&
    Number.isFinite(lng) &&
    lat >= VN_BOUNDS.minLat &&
    lat <= VN_BOUNDS.maxLat &&
    lng >= VN_BOUNDS.minLng &&
    lng <= VN_BOUNDS.maxLng
  );
}

function hashString(value: string): number {
  let h = 2166136261;
  for (let i = 0; i < value.length; i++) {
    h ^= value.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  return h >>> 0;
}

/**
 * Geocode mô phỏng (chưa tích hợp dịch vụ bản đồ trả phí): lấy tâm quận và lệch tối đa ~600m
 * theo giá trị băm của địa chỉ, để các điểm giao trong cùng quận không trùng nhau trên bản đồ.
 */
export function approximateCoordinates(district: string, address = ''): GeoPoint {
  const center = DISTRICT_CENTERS[district?.trim()] || DISTRICT_CENTERS['Quận 1'];
  const h = hashString(`${address.trim().toLowerCase()}|${district}`);
  const dLat = (((h & 0xffff) / 0xffff) - 0.5) * 0.011;
  const dLng = ((((h >>> 16) & 0xffff) / 0xffff) - 0.5) * 0.011;
  return { lat: round6(center.lat + dLat), lng: round6(center.lng + dLng) };
}

export function haversineKm(a: GeoPoint, b: GeoPoint): number {
  const R = 6371;
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const h =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(a.lat)) * Math.cos(toRad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
}

/** Tổng quãng đường đi lần lượt qua các điểm, bắt đầu từ origin (không quay về). */
export function pathLengthKm(origin: GeoPoint, points: GeoPoint[]): number {
  let total = 0;
  let prev = origin;
  for (const p of points) {
    total += haversineKm(prev, p);
    prev = p;
  }
  return total;
}

/**
 * Tối ưu thứ tự ghé các điểm (bài toán đường đi mở bắt đầu từ origin):
 * - Tối đa EXACT_ROUTE_LIMIT điểm (tuyến thông thường của một tài xế): Held-Karp cho lời giải tối ưu chính xác.
 * - Tuyến dài hơn: 2-opt xuất phát từ cả láng giềng gần nhất và thứ tự ban đầu, chọn tuyến ngắn hơn.
 * Trả về chỉ số các điểm theo thứ tự tối ưu; tổng quãng đường không bao giờ dài hơn thứ tự ban đầu.
 */
export const EXACT_ROUTE_LIMIT = 10;

export function routeAlgorithmName(stopCount: number): string {
  return stopCount <= EXACT_ROUTE_LIMIT
    ? 'Held-Karp (tối ưu chính xác, Haversine)'
    : 'Nearest-Neighbor + 2-opt (Haversine)';
}

export function optimizeRoute(origin: GeoPoint, points: GeoPoint[]): number[] {
  const n = points.length;
  if (n <= 1) return points.map((_, i) => i);
  if (n <= EXACT_ROUTE_LIMIT) return exactOpenPath(origin, points);
  // Heuristic cho tuyến dài: chạy 2-opt từ cả thứ tự láng giềng gần nhất lẫn thứ tự ban đầu,
  // lấy kết quả ngắn hơn -> không bao giờ tệ hơn thứ tự gán ban đầu.
  const fromNearest = twoOpt(origin, points, nearestNeighbor(origin, points));
  const fromIdentity = twoOpt(origin, points, points.map((_, i) => i));
  const cost = (order: number[]) => pathLengthKm(origin, order.map((i) => points[i]));
  return cost(fromNearest) <= cost(fromIdentity) ? fromNearest : fromIdentity;
}

/** Held-Karp cho đường đi mở bắt đầu từ origin: O(n²·2ⁿ), dùng khi n ≤ EXACT_ROUTE_LIMIT. */
function exactOpenPath(origin: GeoPoint, points: GeoPoint[]): number[] {
  const n = points.length;
  const full = 1 << n;
  const dist = points.map((a) => points.map((b) => haversineKm(a, b)));
  const dp = Array.from({ length: full }, () => new Float64Array(n).fill(Infinity));
  const parent = Array.from({ length: full }, () => new Int8Array(n).fill(-1));
  for (let j = 0; j < n; j++) dp[1 << j][j] = haversineKm(origin, points[j]);
  for (let mask = 1; mask < full; mask++) {
    for (let j = 0; j < n; j++) {
      const cur = dp[mask][j];
      if (!(mask & (1 << j)) || cur === Infinity) continue;
      for (let k = 0; k < n; k++) {
        if (mask & (1 << k)) continue;
        const next = mask | (1 << k);
        const cand = cur + dist[j][k];
        if (cand < dp[next][k] - 1e-12) {
          dp[next][k] = cand;
          parent[next][k] = j;
        }
      }
    }
  }
  let last = 0;
  for (let j = 1; j < n; j++) if (dp[full - 1][j] < dp[full - 1][last]) last = j;
  const order: number[] = [];
  let mask = full - 1;
  while (last >= 0) {
    order.push(last);
    const prev = parent[mask][last];
    mask &= ~(1 << last);
    last = prev;
  }
  return order.reverse();
}

function nearestNeighbor(origin: GeoPoint, points: GeoPoint[]): number[] {
  const remaining = new Set(points.map((_, i) => i));
  const order: number[] = [];
  let current = origin;
  while (remaining.size > 0) {
    let best = -1;
    let bestDist = Infinity;
    for (const i of remaining) {
      const d = haversineKm(current, points[i]);
      if (d < bestDist) {
        bestDist = d;
        best = i;
      }
    }
    order.push(best);
    remaining.delete(best);
    current = points[best];
  }
  return order;
}

/** 2-opt cho đường đi mở (không quay về điểm xuất phát). */
function twoOpt(origin: GeoPoint, points: GeoPoint[], initial: number[]): number[] {
  const order = [...initial];
  const n = order.length;
  const at = (k: number) => (k < 0 ? origin : points[order[k]]);
  let improved = true;
  let guard = 0;
  while (improved && guard++ < 200) {
    improved = false;
    for (let i = 0; i < n - 1; i++) {
      for (let j = i + 1; j < n; j++) {
        // Đảo đoạn order[i..j]: so sánh cạnh (i-1,i)+(j,j+1) với (i-1,j)+(i,j+1)
        const before = haversineKm(at(i - 1), at(i)) + (j + 1 < n ? haversineKm(at(j), at(j + 1)) : 0);
        const after = haversineKm(at(i - 1), at(j)) + (j + 1 < n ? haversineKm(at(i), at(j + 1)) : 0);
        if (after + 1e-9 < before) {
          const reversed = order.slice(i, j + 1).reverse();
          order.splice(i, reversed.length, ...reversed);
          improved = true;
        }
      }
    }
  }
  return order;
}

/** Điểm đến của link chỉ đường: tọa độ, hoặc địa chỉ dạng chữ để Google Maps tự tìm đúng số nhà. */
export type NavTarget = GeoPoint | string;

/** "88 Võ Văn Ngân" + "Hoàn Kiếm - Hà Nội" -> "88 Võ Văn Ngân, Hoàn Kiếm, Hà Nội, Việt Nam"; thiếu địa chỉ -> null */
export function navigationAddress(address: string | null | undefined, district: string | null | undefined): string | null {
  const a = (address || '').trim();
  if (!a) return null;
  const d = (district || '').trim().replace(/\s+-\s+/g, ', ');
  return [a, d, 'Việt Nam'].filter(Boolean).join(', ');
}

const fmtTarget = (p: NavTarget) => (typeof p === 'string' ? p : `${p.lat},${p.lng}`);

/** Link chỉ đường Google Maps (tối đa 9 điểm dừng trung gian theo giới hạn của URL API). */
export function googleMapsDirectionsUrl(origin: GeoPoint, stops: NavTarget[]): string | null {
  if (stops.length === 0) return null;
  const fmt = fmtTarget;
  const limited = stops.slice(0, 10);
  const destination = limited[limited.length - 1];
  const waypoints = limited.slice(0, -1).map(fmt).join('|');
  const params = new URLSearchParams({
    api: '1',
    origin: fmt(origin),
    destination: fmt(destination),
    travelmode: 'driving',
  });
  if (waypoints) params.set('waypoints', waypoints);
  return `https://www.google.com/maps/dir/?${params.toString()}`;
}

export function googleMapsPointUrl(p: NavTarget): string {
  const params = new URLSearchParams({ api: '1', destination: fmtTarget(p), travelmode: 'driving' });
  return `https://www.google.com/maps/dir/?${params.toString()}`;
}

/** Thời gian di chuyển ước tính trong nội thành: 25 km/h. */
export const AVERAGE_SPEED_KMH = 25;
/** Thời gian thao tác tại mỗi điểm (gọi khách, giao nhận, thu COD). */
export const SERVICE_MINUTES_PER_STOP = 5;

export function travelMinutes(km: number): number {
  return (km / AVERAGE_SPEED_KMH) * 60;
}

export function round2(v: number): number {
  return Math.round(v * 100) / 100;
}

function round6(v: number): number {
  return Math.round(v * 1e6) / 1e6;
}

function toRad(deg: number): number {
  return (deg * Math.PI) / 180;
}
