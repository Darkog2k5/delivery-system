/**
 * SOA – Client gọi Geocoding Service (Domain 6) để lấy tọa độ thật của địa chỉ lấy / giao hàng.
 *
 * Tìm dịch vụ (service discovery):
 *  1. Có CONSUL_HTTP_ADDR -> hỏi Consul danh sách instance geocoding-service đang healthy (cache 30 giây).
 *  2. Không tìm được qua Consul -> dùng GEOCODING_SERVICE_URL (nếu có).
 *  3. Không có cả hai (chạy local) -> tắt; Dispatch dùng tọa độ xấp xỉ như trước.
 *
 * Mọi lỗi đều trả null để nơi gọi giữ tọa độ xấp xỉ – Dispatch không bao giờ dừng vì Geocoding lỗi.
 */
export const GEOCODING_SERVICE_NAME = 'geocoding-service';

export interface GeocodeResult {
  lat: number;
  lng: number;
  accuracy: 'EXACT' | 'APPROXIMATE';
  provider: string;
  matchedAddress: string | null;
  fallbackReason: string | null;
  cached: boolean;
}

const DISCOVERY_TTL_MS = 30_000;
/** Geocoding Service xếp hàng yêu cầu (1 yêu cầu/giây tới Nominatim) nên cho phép chờ lâu hơn bình thường. */
const REQUEST_TIMEOUT_MS = 20_000;

let discovered: { url: string; at: number } | null = null;

export function geocodingEnabled(): boolean {
  return Boolean(process.env.CONSUL_HTTP_ADDR || process.env.GEOCODING_SERVICE_URL);
}

async function discoverViaConsul(): Promise<string | null> {
  const consul = process.env.CONSUL_HTTP_ADDR;
  if (!consul) return null;
  if (discovered && Date.now() - discovered.at < DISCOVERY_TTL_MS) return discovered.url;
  try {
    const res = await fetch(`${consul}/v1/health/service/${GEOCODING_SERVICE_NAME}?passing=true`, {
      signal: AbortSignal.timeout(2000),
    });
    if (!res.ok) return null;
    const entries = (await res.json()) as Array<{ Service: { Address: string; Port: number }; Node: { Address: string } }>;
    if (!entries.length) return null;
    // Cân bằng tải phía client: chọn ngẫu nhiên một instance healthy
    const e = entries[Math.floor(Math.random() * entries.length)];
    const url = `http://${e.Service.Address || e.Node.Address}:${e.Service.Port}`;
    discovered = { url, at: Date.now() };
    return url;
  } catch {
    return null;
  }
}

async function baseUrl(): Promise<string | null> {
  return (await discoverViaConsul()) || process.env.GEOCODING_SERVICE_URL || null;
}

export async function geocodeAddress(address: string, district: string): Promise<GeocodeResult | null> {
  if (!geocodingEnabled()) return null;
  const base = await baseUrl();
  if (!base) return null;
  try {
    const qs = new URLSearchParams({ address: address || '', district: district || '' });
    const res = await fetch(`${base}/api/geo/geocode?${qs.toString()}`, {
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
    if (!res.ok) return null;
    const body = (await res.json()) as { data?: GeocodeResult };
    const d = body?.data;
    return d && Number.isFinite(d.lat) && Number.isFinite(d.lng) ? d : null;
  } catch {
    discovered = null; // instance có thể đã chết -> lần sau hỏi lại Consul
    return null;
  }
}
