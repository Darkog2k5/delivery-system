/**
 * UC19 / UC31: Tiện ích địa lý & tối ưu lộ trình đường bộ cho Miền Điều phối.
 * - Geocode dự phòng: tọa độ trung tâm quận + độ lệch cố định sinh từ địa chỉ.
 * - Tối ưu lộ trình (Held-Karp chính xác / Nearest-Neighbor + 2-opt bất đối xứng) chạy trên
 *   ma trận khoảng cách đường bộ thực tế lấy từ OSRM (KHÔNG dùng khoảng cách đường chim bay Haversine).
 * - Sinh link chỉ đường Google Maps theo địa chỉ thực tế.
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
 * Geocode dự phòng khi Nominatim không tìm được số nhà: lấy tâm quận và lệch tối đa ~600m
 * theo giá trị băm của địa chỉ, để các điểm giao trong cùng quận không trùng nhau trên bản đồ.
 */
export function approximateCoordinates(district: string, address = ''): GeoPoint {
  const center = DISTRICT_CENTERS[district?.trim()] || DISTRICT_CENTERS['Quận 1'];
  const h = hashString(`${address.trim().toLowerCase()}|${district}`);
  const dLat = (((h & 0xffff) / 0xffff) - 0.5) * 0.011;
  const dLng = ((((h >>> 16) & 0xffff) / 0xffff) - 0.5) * 0.011;
  return { lat: round6(center.lat + dLat), lng: round6(center.lng + dLng) };
}

/**
 * Tổng quãng đường bộ thực tế theo ma trận OSRM (index 0 là origin, index 1..n là các điểm dừng).
 * Hỗ trợ ma trận bất đối xứng (đường một chiều: dist[a][b] !== dist[b][a]).
 */
export function pathLengthKm(distancesKm: number[][], order: number[]): number {
  let total = 0;
  let prevIdx = 0;
  for (const stopIdx of order) {
    const nextIdx = stopIdx + 1;
    total += distancesKm[prevIdx][nextIdx];
    prevIdx = nextIdx;
  }
  return total;
}

/**
 * Tối ưu thứ tự ghé các điểm trên ma trận khoảng cách đường bộ OSRM (đường đi mở bắt đầu từ origin = index 0):
 * - Tối đa EXACT_ROUTE_LIMIT điểm: Held-Karp (quy hoạch động bitmask) cho lời giải tối ưu chính xác trên đồ thị có hướng.
 * - Tuyến dài hơn: Nearest-Neighbor + 2-opt hỗ trợ ma trận bất đối xứng (đường một chiều), so sánh với thứ tự gốc.
 */
export const EXACT_ROUTE_LIMIT = 10;

export function routeAlgorithmName(stopCount: number): string {
  return stopCount <= EXACT_ROUTE_LIMIT
    ? 'Held-Karp (tối ưu chính xác, đường bộ OSRM)'
    : 'Nearest-Neighbor + 2-opt (đường bộ OSRM)';
}

export function optimizeRoute(distancesKm: number[][], stopCount: number): number[] {
  if (stopCount <= 1) return Array.from({ length: stopCount }, (_, i) => i);
  if (stopCount <= EXACT_ROUTE_LIMIT) return exactOpenPath(distancesKm, stopCount);

  const identity = Array.from({ length: stopCount }, (_, i) => i);
  const fromNearest = twoOptAsymmetric(distancesKm, nearestNeighbor(distancesKm, stopCount));
  const fromIdentity = twoOptAsymmetric(distancesKm, identity);
  return pathLengthKm(distancesKm, fromNearest) <= pathLengthKm(distancesKm, fromIdentity)
    ? fromNearest
    : fromIdentity;
}

/** Held-Karp cho đường đi mở có hướng bắt đầu từ origin (index 0): O(n²·2ⁿ), tối ưu chính xác cả khi có đường 1 chiều. */
function exactOpenPath(distancesKm: number[][], n: number): number[] {
  const full = 1 << n;
  const dp = Array.from({ length: full }, () => new Float64Array(n).fill(Infinity));
  const parent = Array.from({ length: full }, () => new Int8Array(n).fill(-1));

  for (let j = 0; j < n; j++) {
    dp[1 << j][j] = distancesKm[0][j + 1];
  }
  for (let mask = 1; mask < full; mask++) {
    for (let j = 0; j < n; j++) {
      const cur = dp[mask][j];
      if (!(mask & (1 << j)) || cur === Infinity) continue;
      for (let k = 0; k < n; k++) {
        if (mask & (1 << k)) continue;
        const next = mask | (1 << k);
        const cand = cur + distancesKm[j + 1][k + 1];
        if (cand < dp[next][k] - 1e-12) {
          dp[next][k] = cand;
          parent[next][k] = j;
        }
      }
    }
  }
  let last = 0;
  for (let j = 1; j < n; j++) {
    if (dp[full - 1][j] < dp[full - 1][last]) last = j;
  }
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

function nearestNeighbor(distancesKm: number[][], n: number): number[] {
  const remaining = new Set(Array.from({ length: n }, (_, i) => i));
  const order: number[] = [];
  let currentIdx = 0;
  while (remaining.size > 0) {
    let best = -1;
    let bestDist = Infinity;
    for (const i of remaining) {
      const d = distancesKm[currentIdx][i + 1];
      if (d < bestDist) {
        bestDist = d;
        best = i;
      }
    }
    order.push(best);
    remaining.delete(best);
    currentIdx = best + 1;
  }
  return order;
}

/**
 * 2-opt cho đồ thị đường bộ CÓ HƯỚNG (bất đối xứng do đường một chiều):
 * Khi đảo đoạn order[i..j], hướng các cạnh bên trong đoạn cũng đảo ngược nên cần tính đúng
 * chi phí có hướng của cả đoạn [i-1 .. j+1] trước và sau khi đảo.
 */
function twoOptAsymmetric(distancesKm: number[][], initial: number[]): number[] {
  const order = [...initial];
  const n = order.length;
  const nodeAt = (k: number) => (k < 0 ? 0 : order[k] + 1);
  let improved = true;
  let guard = 0;
  while (improved && guard++ < 200) {
    improved = false;
    for (let i = 0; i < n - 1; i++) {
      for (let j = i + 1; j < n; j++) {
        let before = distancesKm[nodeAt(i - 1)][nodeAt(i)];
        for (let k = i; k < j; k++) before += distancesKm[nodeAt(k)][nodeAt(k + 1)];
        if (j + 1 < n) before += distancesKm[nodeAt(j)][nodeAt(j + 1)];

        let after = distancesKm[nodeAt(i - 1)][nodeAt(j)];
        for (let k = j; k > i; k--) after += distancesKm[nodeAt(k)][nodeAt(k - 1)];
        if (j + 1 < n) after += distancesKm[nodeAt(i)][nodeAt(j + 1)];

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

/** Thời gian thao tác tại mỗi điểm (gọi khách, giao nhận, thu COD). */
export const SERVICE_MINUTES_PER_STOP = 5;

export function round2(v: number): number {
  return Math.round(v * 100) / 100;
}

function round6(v: number): number {
  return Math.round(v * 1e6) / 1e6;
}
