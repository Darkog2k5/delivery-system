import { clearRoutingCache, fetchRoadMatrix, fetchRoadRoute, setRoutingTransportForTest } from './routing-client';

describe('OSRM Routing Client (Geocoding Service / Direct OSRM)', () => {
  const env = { ...process.env };

  beforeEach(() => {
    setRoutingTransportForTest(null);
    clearRoutingCache();
    delete process.env.CONSUL_HTTP_ADDR;
    delete process.env.GEOCODING_SERVICE_URL;
    process.env.OSRM_BASE_URL = 'https://osrm.test';
  });

  afterEach(() => {
    process.env = { ...env };
    clearRoutingCache();
    jest.restoreAllMocks();
  });

  it('prefers Geocoding Service /api/geo/route when GEOCODING_SERVICE_URL is configured', async () => {
    process.env.GEOCODING_SERVICE_URL = 'http://geo:8087';
    const calls: string[] = [];
    (global as any).fetch = jest.fn(async (input: string) => {
      calls.push(input);
      return {
        ok: true,
        json: async () => ({
          status: 200,
          data: {
            distanceKm: 11.78,
            durationMinutes: 13.0,
            legDistancesKm: [11.78],
            legDurationsMinutes: [13.0],
            geometry: [{ lat: 10.7769, lng: 106.7009 }, { lat: 10.8494, lng: 106.7537 }],
            provider: 'OSRM',
          },
        }),
      };
    });

    const r = await fetchRoadRoute([
      { lat: 10.7769, lng: 106.7009 },
      { lat: 10.8494, lng: 106.7537 },
    ]);
    expect(r.distanceKm).toBe(11.78);
    expect(r.durationMinutes).toBe(13.0);
    expect(r.provider).toBe('OSRM');
    expect(calls[0]).toBe('http://geo:8087/api/geo/route');
  });

  it('calls OSRM Table API directly when Geocoding Service is not configured', async () => {
    const calls: string[] = [];
    (global as any).fetch = jest.fn(async (input: string) => {
      calls.push(input);
      return {
        ok: true,
        json: async () => ({
          code: 'Ok',
          distances: [[0, 11780.9], [11890.0, 0]],
          durations: [[0, 777.6], [810.0, 0]],
        }),
      };
    });

    const m = await fetchRoadMatrix([
      { lat: 10.7769, lng: 106.7009 },
      { lat: 10.8494, lng: 106.7537 },
    ]);
    expect(m.distancesKm).toEqual([[0, 11.78], [11.89, 0]]);
    expect(m.durationsMinutes).toEqual([[0, 13], [13.5, 0]]);
    expect(calls[0]).toContain('https://osrm.test/table/v1/driving/106.700900,10.776900;106.753700,10.849400');
  });

  it('throws 503 ERR_ROUTING_UNAVAILABLE instead of falling back to Haversine when OSRM is unreachable', async () => {
    (global as any).fetch = jest.fn(async () => {
      throw new Error('ECONNREFUSED');
    });

    await expect(
      fetchRoadRoute([
        { lat: 10.7769, lng: 106.7009 },
        { lat: 10.8494, lng: 106.7537 },
      ]),
    ).rejects.toMatchObject({ response: { errorCode: 'ERR_ROUTING_UNAVAILABLE' } });
  });
});
