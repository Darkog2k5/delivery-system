import type { GeoPoint } from '../domain/geo';

/**
 * Client gọi OSRM để lấy quãng đường bộ thật. Mặc định dùng server công cộng router.project-osrm.org:
 *  - chỉ gửi tọa độ, không gửi tên, số điện thoại, địa chỉ hay mã vận đơn;
 *  - server giới hạn 1 yêu cầu/giây nên các lần gọi được xếp hàng và kết quả được nhớ lại.
 *
 * Mọi lỗi (chưa bật, mất mạng, quá tải, không có đường nối) đều trả null để nơi gọi quay về
 * khoảng cách đường chim bay – tài xế luôn xem được lộ trình.
 */
const REQUEST_TIMEOUT_MS = 5000;
/** Hàng đợi dài hơn mức này thì thôi, không bắt người dùng chờ. */
const MAX_QUEUE_WAIT_MS = 4000;
/** Sau khi mất kết nối hoặc bị từ chối vì quá tải thì nghỉ một lúc. */
const COOLDOWN_MS = 30_000;
/** Giới hạn số điểm mỗi yêu cầu của server công cộng. */
export const MAX_POINTS = 100;
/** Điểm cách con đường gần nhất quá mức này thì kết quả không còn ý nghĩa. */
const MAX_SNAP_METERS = 1000;
const CACHE_TTL_MS = 30 * 60_000;
const CACHE_MAX = 200;

const cache = new Map<string, { at: number; value: Promise<unknown> }>();
let nextSlot = 0;
let retryAfter = 0;

interface OsrmBody {
  code: string;
}

/** Khoảng cách tối thiểu giữa hai yêu cầu; đặt OSRM_MIN_INTERVAL_MS=0 nếu sau này tự host. */
function minIntervalMs(): number {
  const v = Number(process.env.OSRM_MIN_INTERVAL_MS ?? 1100);
  return Number.isFinite(v) && v >= 0 ? v : 1100;
}

async function send<T extends OsrmBody>(url: string): Promise<T | null> {
  const now = Date.now();
  const slot = Math.max(now, nextSlot);
  if (now < retryAfter || slot - now > MAX_QUEUE_WAIT_MS) return null;
  nextSlot = slot + minIntervalMs();
  if (slot > now) await new Promise((resolve) => setTimeout(resolve, slot - now));
  if (Date.now() < retryAfter) return null; // yêu cầu xếp trước vừa gặp lỗi kết nối
  try {
    const res = await fetch(url, {
      headers: { 'User-Agent': 'delivery-route-client/1.0' },
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
    if (res.status === 429 || res.status >= 500) throw new Error(`HTTP ${res.status}`);
    const body = (await res.json()) as T;
    return res.ok && body.code === 'Ok' ? body : null;
  } catch (err: any) {
    retryAfter = Date.now() + COOLDOWN_MS;
    console.warn(`[osrm] ${err?.message || err} – tạm dùng khoảng cách đường chim bay`);
    return null;
  }
}

function call<T extends OsrmBody>(service: 'table' | 'route', points: GeoPoint[], query: string): Promise<T | null> {
  const base = process.env.OSRM_URL;
  if (!base || points.length < 2 || points.length > MAX_POINTS) return Promise.resolve(null);
  // 4 chữ số thập phân (~11 m): đủ chính xác, và GPS nhích vài mét không phải gọi lại
  const coords = points.map((p) => `${p.lng.toFixed(4)},${p.lat.toFixed(4)}`).join(';');
  const url = `${base.replace(/\/+$/, '')}/${service}/v1/driving/${coords}?${query}`;

  const hit = cache.get(url);
  if (hit && Date.now() - hit.at < CACHE_TTL_MS) return hit.value as Promise<T | null>;
  const value = send<T>(url).then((body) => {
    if (!body) cache.delete(url); // không nhớ lỗi, lần sau thử lại
    return body;
  });
  cache.delete(url);
  cache.set(url, { at: Date.now(), value });
  if (cache.size > CACHE_MAX) cache.delete(cache.keys().next().value as string);
  return value;
}

/** Bảng quãng đường bộ (km): matrix[i][j] là từ điểm i tới điểm j; hai chiều có thể khác nhau vì đường một chiều. */
export async function roadDistanceMatrix(points: GeoPoint[]): Promise<number[][] | null> {
  const body = await call<OsrmBody & { distances: (number | null)[][]; sources: { distance: number }[] }>(
    'table',
    points,
    'annotations=distance',
  );
  if (!body || body.sources.some((w) => w.distance > MAX_SNAP_METERS)) return null;
  if (body.distances.some((row) => row.some((d) => d === null))) return null;
  return body.distances.map((row) => row.map((d) => (d as number) / 1000));
}

/**
 * Hỏi quãng đường cho nhiều nhóm điểm, trả về hàm tra km giữa hai điểm cùng nhóm.
 * Nhóm nào không lấy được thì tra ra null, các nhóm khác vẫn dùng được.
 */
export async function roadDistanceLookup(
  groups: GeoPoint[][],
  keyOf: (p: GeoPoint) => string,
): Promise<(from: GeoPoint, to: GeoPoint) => number | null> {
  const tables = await Promise.all(groups.map(async (points) => ({
    index: new Map(points.map((p, i) => [keyOf(p), i])),
    // Một điểm duy nhất: tài xế đang ở ngay điểm lấy hàng
    km: points.length === 1 ? [[0]] : await roadDistanceMatrix(points),
  })));
  return (from, to) => {
    for (const { index, km } of tables) {
      const i = index.get(keyOf(from));
      const j = index.get(keyOf(to));
      if (km && i !== undefined && j !== undefined) return km[i][j];
    }
    return null;
  };
}

/** Hình dạng đường đi qua các điểm theo đúng thứ tự, để vẽ bám theo đường phố. */
export async function roadPath(points: GeoPoint[]): Promise<GeoPoint[] | null> {
  const body = await call<OsrmBody & { routes: { geometry: { coordinates: [number, number][] } }[] }>(
    'route',
    points,
    'overview=full&geometries=geojson&steps=false',
  );
  const coordinates = body?.routes?.[0]?.geometry?.coordinates;
  return coordinates?.length ? coordinates.map(([lng, lat]) => ({ lat, lng })) : null;
}

/** Chỉ dùng trong test. */
export function resetRoadRouting(): void {
  cache.clear();
  nextSlot = 0;
  retryAfter = 0;
}
