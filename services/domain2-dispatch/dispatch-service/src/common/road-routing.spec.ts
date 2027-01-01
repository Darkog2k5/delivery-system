import { resetRoadRouting, roadDistanceMatrix, roadPath } from './road-routing';

const A = { lat: 10.77, lng: 106.7 };
const B = { lat: 10.85, lng: 106.75 };
const realFetch = global.fetch;
const reply = (body: unknown, status = 200) =>
  jest.fn(async (_url: string) => ({ ok: status < 400, status, json: async () => body }));
const table = (distances: (number | null)[][], snap = 5) => ({ code: 'Ok', distances, sources: distances.map(() => ({ distance: snap })) });

describe('OSRM – quãng đường bộ', () => {
  beforeEach(() => {
    process.env.OSRM_URL = 'http://osrm:5000/';
    process.env.OSRM_MIN_INTERVAL_MS = '0';
    resetRoadRouting();
    jest.spyOn(console, 'warn').mockImplementation(() => undefined);
  });
  afterEach(() => {
    delete process.env.OSRM_URL;
    delete process.env.OSRM_MIN_INTERVAL_MS;
    global.fetch = realFetch;
    jest.restoreAllMocks();
  });

  it('sends only lng,lat and converts metres to km', async () => {
    const f = reply(table([[0, 12_300], [11_000, 0]]));
    global.fetch = f as any;
    expect(await roadDistanceMatrix([A, B])).toEqual([[0, 12.3], [11, 0]]);
    expect(f.mock.calls[0][0]).toBe(
      'http://osrm:5000/table/v1/driving/106.7000,10.7700;106.7500,10.8500?annotations=distance',
    );
  });

  it('returns null when a point is off the map, unreachable, or OSRM answers an error', async () => {
    global.fetch = reply(table([[0, 1], [1, 0]], 5000)) as any;
    expect(await roadDistanceMatrix([A, B])).toBeNull();
    resetRoadRouting();
    global.fetch = reply(table([[0, null], [1, 0]])) as any;
    expect(await roadDistanceMatrix([A, B])).toBeNull();
    resetRoadRouting();
    global.fetch = reply({ code: 'NoSegment' }, 400) as any;
    expect(await roadDistanceMatrix([A, B])).toBeNull();
  });

  it('is off without OSRM_URL, for a single point and above the table limit', async () => {
    const f = reply(table([[0]]));
    global.fetch = f as any;
    expect(await roadDistanceMatrix([A])).toBeNull();
    expect(await roadDistanceMatrix(Array(101).fill(A))).toBeNull();
    delete process.env.OSRM_URL;
    expect(await roadDistanceMatrix([A, B])).toBeNull();
    expect(f).not.toHaveBeenCalled();
  });

  it('pauses after a connection failure so later requests do not wait', async () => {
    const f = jest.fn(async () => {
      throw new Error('ECONNREFUSED');
    });
    global.fetch = f as any;
    expect(await roadDistanceMatrix([A, B])).toBeNull();
    expect(await roadPath([A, B])).toBeNull();
    expect(f).toHaveBeenCalledTimes(1);
  });

  it('pauses when the public server says it is overloaded', async () => {
    const f = reply({}, 429);
    global.fetch = f as any;
    expect(await roadDistanceMatrix([A, B])).toBeNull();
    expect(await roadDistanceMatrix([B, A])).toBeNull();
    expect(f).toHaveBeenCalledTimes(1);
  });

  it('remembers results, shares concurrent calls and ignores GPS jitter', async () => {
    const f = reply(table([[0, 1000], [1000, 0]]));
    global.fetch = f as any;
    await Promise.all([roadDistanceMatrix([A, B]), roadDistanceMatrix([A, B])]);
    await roadDistanceMatrix([{ lat: A.lat + 0.00001, lng: A.lng }, B]);
    expect(f).toHaveBeenCalledTimes(1);
  });

  it('keeps the minimum gap between requests and gives up when the queue is too long', async () => {
    process.env.OSRM_MIN_INTERVAL_MS = '120';
    const times: number[] = [];
    global.fetch = (async () => {
      times.push(Date.now());
      return { ok: true, status: 200, json: async () => table([[0, 1000], [1000, 0]]) };
    }) as any;
    await Promise.all([1, 2, 3].map((i) => roadDistanceMatrix([A, { lat: 10.8 + i / 100, lng: 106.7 }])));
    expect(times).toHaveLength(3);
    expect(times[2] - times[0]).toBeGreaterThanOrEqual(220);

    resetRoadRouting();
    process.env.OSRM_MIN_INTERVAL_MS = '10000';
    expect(await roadDistanceMatrix([A, B])).not.toBeNull();
    expect(await roadDistanceMatrix([B, A])).toBeNull();
  });

  it('returns the street geometry as lat/lng points', async () => {
    global.fetch = reply({ code: 'Ok', routes: [{ geometry: { coordinates: [[106.7, 10.77], [106.71, 10.8]] } }] }) as any;
    expect(await roadPath([A, B])).toEqual([{ lat: 10.77, lng: 106.7 }, { lat: 10.8, lng: 106.71 }]);
  });
});
