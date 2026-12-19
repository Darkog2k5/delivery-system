import { geocodeAddress } from './geocoding-client';
import { resetEnrichmentState, scheduleEnrichment } from './geo-enrichment';
import { InMemoryRepository } from '../testing/in-memory-repository';
import { DispatchOrderEntity } from '../entities/dispatch-order.entity';
import { makeOrder } from '../testing/fixtures';
import { googleMapsDirectionsUrl, googleMapsPointUrl, navigationAddress } from '../domain/geo';

type FetchArgs = [string, RequestInit?];

/** fetch giả: Consul trả 1 instance geocoding-service, Geocoding trả kết quả theo địa chỉ. */
function mockFetch(answer: (url: URL) => any, consulEntries = [{ Service: { Address: 'geo-1', Port: 8087 }, Node: { Address: '10.0.0.9' } }]) {
  const calls: string[] = [];
  const fn = jest.fn(async (...[input]: FetchArgs) => {
    const url = new URL(String(input));
    calls.push(url.toString());
    if (url.pathname.startsWith('/v1/health/service/')) {
      return { ok: true, json: async () => consulEntries } as any;
    }
    const data = answer(url);
    if (data instanceof Error) throw data;
    return { ok: true, json: async () => ({ status: 200, data }) } as any;
  });
  (global as any).fetch = fn;
  return calls;
}

const flush = () => new Promise((r) => setTimeout(r, 20));

describe('SOA – Dispatch gọi Geocoding Service (tìm qua Consul)', () => {
  const env = { ...process.env };
  afterEach(() => {
    process.env = { ...env };
    resetEnrichmentState();
    jest.restoreAllMocks();
  });

  it('is disabled without Consul or a fixed URL (local mode)', async () => {
    delete process.env.CONSUL_HTTP_ADDR;
    delete process.env.GEOCODING_SERVICE_URL;
    const calls = mockFetch(() => ({}));
    expect(await geocodeAddress('120 Lê Lợi', 'Quận 1')).toBeNull();
    expect(calls).toHaveLength(0);
  });

  it('discovers the service through Consul, then calls /api/geo/geocode', async () => {
    process.env.CONSUL_HTTP_ADDR = 'http://consul:8500';
    const calls = mockFetch(() => ({ lat: 10.85, lng: 106.77, accuracy: 'EXACT', provider: 'NOMINATIM' }));
    const r = await geocodeAddress('88 Võ Văn Ngân', 'TP. Thủ Đức');
    expect(r).toMatchObject({ lat: 10.85, accuracy: 'EXACT' });
    expect(calls[0]).toContain('consul:8500/v1/health/service/geocoding-service?passing=true');
    expect(calls[1]).toContain('http://geo-1:8087/api/geo/geocode?address=88+V');
  });

  it('returns null (caller keeps approximate point) when the service fails', async () => {
    process.env.GEOCODING_SERVICE_URL = 'http://geocoding:8087';
    mockFetch(() => new Error('ECONNREFUSED'), []);
    expect(await geocodeAddress('120 Lê Lợi', 'Quận 1')).toBeNull();
  });

  it('enriches an order in the background and only overwrites coordinates', async () => {
    process.env.GEOCODING_SERVICE_URL = 'http://geocoding:8087';
    mockFetch((url) =>
      url.searchParams.get('district') === 'Quận 1'
        ? { lat: 10.7701, lng: 106.7031, accuracy: 'EXACT', provider: 'NOMINATIM' }
        : { lat: 10.8, lng: 106.7, accuracy: 'APPROXIMATE', provider: 'DISTRICT_CATALOG', fallbackReason: 'NOT_FOUND' },
    );
    const repo = new InMemoryRepository<DispatchOrderEntity>('trackingCode');
    await repo.save(makeOrder('FDL1', 'CREATED', null, {
      senderLat: 1, senderLng: 1, senderGeoAccuracy: 'APPROXIMATE',
      receiverLat: 2, receiverLng: 2, receiverGeoAccuracy: 'APPROXIMATE', receiverDistrict: 'Quận 7',
    }));

    scheduleEnrichment(repo as any, 'FDL1');
    scheduleEnrichment(repo as any, 'FDL1'); // trùng -> bỏ qua
    await flush();

    const o = (await repo.findOneBy({ trackingCode: 'FDL1' }))!;
    expect(o).toMatchObject({ senderLat: 10.7701, senderGeoAccuracy: 'EXACT' });
    // người nhận không tìm thấy trên bản đồ -> giữ nguyên tọa độ xấp xỉ
    expect(o).toMatchObject({ receiverLat: 2, receiverGeoAccuracy: 'APPROXIMATE', orderStatus: 'CREATED' });
  });
});

describe('Chỉ đường bằng địa chỉ (Google Maps tự tìm đúng số nhà)', () => {
  it('builds a readable address and address-based links', () => {
    expect(navigationAddress('12 Hàng Bạc', 'Hoàn Kiếm - Hà Nội')).toBe('12 Hàng Bạc, Hoàn Kiếm, Hà Nội, Việt Nam');
    expect(navigationAddress('  ', 'Quận 1')).toBeNull();

    const point = googleMapsPointUrl('88 Võ Văn Ngân, TP. Thủ Đức, Việt Nam');
    expect(new URL(point).searchParams.get('destination')).toBe('88 Võ Văn Ngân, TP. Thủ Đức, Việt Nam');

    const url = new URL(googleMapsDirectionsUrl({ lat: 10.77, lng: 106.7 }, ['A, Quận 1, Việt Nam', { lat: 10.8, lng: 106.6 }, 'B, Quận 3, Việt Nam'])!);
    expect(url.searchParams.get('origin')).toBe('10.77,106.7');
    expect(url.searchParams.get('waypoints')).toBe('A, Quận 1, Việt Nam|10.8,106.6');
    expect(url.searchParams.get('destination')).toBe('B, Quận 3, Việt Nam');
  });
});
