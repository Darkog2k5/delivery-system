import { ServiceUnavailableException } from '@nestjs/common';
import { GeoPoint, round2 } from '../domain/geo';
import { GEOCODING_SERVICE_NAME } from './geocoding-client';

/**
 * Client định tuyến đường bộ thực tế bằng OSRM (OpenStreetMap road network).
 * Ưu tiên gọi qua Geocoding Service (Domain 6: /api/geo/route, /api/geo/matrix - tìm qua Consul hoặc GEOCODING_SERVICE_URL).
 * Nếu không cấu hình Geocoding Service, gọi trực tiếp OSRM API (mặc định https://router.project-osrm.org).
 * Tuyệt đối không dùng khoảng cách đường chim bay (Haversine).
 */

export interface RoadRouteResult {
  distanceKm: number;
  durationMinutes: number;
  legDistancesKm: number[];
  legDurationsMinutes: number[];
  geometry: GeoPoint[];
  provider: string;
}

export interface RoadMatrixResult {
  distancesKm: number[][];
  durationsMinutes: number[][];
  provider: string;
}

export interface RoutingTransport {
  route(waypoints: GeoPoint[]): Promise<RoadRouteResult>;
  matrix(points: GeoPoint[]): Promise<RoadMatrixResult>;
}

const DEFAULT_OSRM_BASE = 'https://router.project-osrm.org';
const REQUEST_TIMEOUT_MS = 12_000;
const DISCOVERY_TTL_MS = 30_000;
const CACHE_LIMIT = 500;

let discoveredGeo: { url: string; at: number } | null = null;
let testTransport: RoutingTransport | null = null;
const routeCache = new Map<string, RoadRouteResult>();
const matrixCache = new Map<string, RoadMatrixResult>();

export function setRoutingTransportForTest(transport: RoutingTransport | null) {
  testTransport = transport;
  routeCache.clear();
  matrixCache.clear();
}

export function clearRoutingCache() {
  routeCache.clear();
  matrixCache.clear();
}

function cacheSet<T>(cache: Map<string, T>, key: string, value: T) {
  if (cache.size >= CACHE_LIMIT) {
    const oldest = cache.keys().next().value;
    if (oldest !== undefined) cache.delete(oldest);
  }
  cache.set(key, value);
}

function cacheKey(points: GeoPoint[]): string {
  return points.map((p) => `${p.lat.toFixed(5)},${p.lng.toFixed(5)}`).join(';');
}

function formatOsrmCoords(points: GeoPoint[]): string {
  return points.map((p) => `${p.lng.toFixed(6)},${p.lat.toFixed(6)}`).join(';');
}

async function discoverGeoService(): Promise<string | null> {
  const consul = process.env.CONSUL_HTTP_ADDR;
  if (consul) {
    if (discoveredGeo && Date.now() - discoveredGeo.at < DISCOVERY_TTL_MS) {
      return discoveredGeo.url;
    }
    try {
      const res = await fetch(`${consul}/v1/health/service/${GEOCODING_SERVICE_NAME}?passing=true`, {
        signal: AbortSignal.timeout(2000),
      });
      if (res.ok) {
        const entries = (await res.json()) as Array<{ Service: { Address: string; Port: number }; Node: { Address: string } }>;
        if (entries.length > 0) {
          const e = entries[Math.floor(Math.random() * entries.length)];
          const url = `http://${e.Service.Address || e.Node.Address}:${e.Service.Port}`;
          discoveredGeo = { url, at: Date.now() };
          return url;
        }
      }
    } catch {
      discoveredGeo = null;
    }
  }
  return process.env.GEOCODING_SERVICE_URL || null;
}

async function routeViaGeoService(baseUrl: string, waypoints: GeoPoint[]): Promise<RoadRouteResult | null> {
  try {
    const res = await fetch(`${baseUrl}/api/geo/route`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ waypoints }),
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
    if (!res.ok) return null;
    const body = (await res.json()) as { data?: RoadRouteResult };
    const d = body?.data;
    if (!d || !Number.isFinite(d.distanceKm) || !Number.isFinite(d.durationMinutes)) return null;
    return d;
  } catch {
    discoveredGeo = null;
    return null;
  }
}

async function matrixViaGeoService(baseUrl: string, points: GeoPoint[]): Promise<RoadMatrixResult | null> {
  try {
    const res = await fetch(`${baseUrl}/api/geo/matrix`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ points }),
      signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
    });
    if (!res.ok) return null;
    const body = (await res.json()) as { data?: RoadMatrixResult };
    const d = body?.data;
    if (!d || !Array.isArray(d.distancesKm) || !Array.isArray(d.durationsMinutes)) return null;
    return d;
  } catch {
    discoveredGeo = null;
    return null;
  }
}

async function routeDirectOsrm(waypoints: GeoPoint[]): Promise<RoadRouteResult> {
  const base = (process.env.OSRM_BASE_URL || DEFAULT_OSRM_BASE).replace(/\/+$/, '');
  const coords = formatOsrmCoords(waypoints);
  const res = await fetch(`${base}/route/v1/driving/${coords}?overview=simplified&geometries=geojson`, {
    headers: { Accept: 'application/json', 'User-Agent': 'FDeli-Delivery-Demo/1.0' },
    signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
  });
  if (!res.ok) {
    throw new Error(`OSRM Route HTTP ${res.status}`);
  }
  const body = (await res.json()) as {
    code?: string;
    routes?: Array<{
      distance: number;
      duration: number;
      legs?: Array<{ distance: number; duration: number }>;
      geometry?: { coordinates?: [number, number][] };
    }>;
  };
  if (body.code !== 'Ok' || !body.routes?.length) {
    throw new Error(`OSRM Route không hợp lệ: ${body.code || 'EMPTY'}`);
  }
  const best = body.routes[0];
  const legs = best.legs || [];
  const geometry: GeoPoint[] = (best.geometry?.coordinates || []).map(([lng, lat]) => ({
    lat: Math.round(lat * 1e6) / 1e6,
    lng: Math.round(lng * 1e6) / 1e6,
  }));
  return {
    distanceKm: round2(best.distance / 1000),
    durationMinutes: Math.round((best.duration / 60) * 10) / 10,
    legDistancesKm: legs.map((l) => round2(l.distance / 1000)),
    legDurationsMinutes: legs.map((l) => Math.round((l.duration / 60) * 10) / 10),
    geometry: geometry.length >= 2 ? geometry : waypoints,
    provider: 'OSRM',
  };
}

async function matrixDirectOsrm(points: GeoPoint[]): Promise<RoadMatrixResult> {
  const base = (process.env.OSRM_BASE_URL || DEFAULT_OSRM_BASE).replace(/\/+$/, '');
  const coords = formatOsrmCoords(points);
  const res = await fetch(`${base}/table/v1/driving/${coords}?annotations=distance,duration`, {
    headers: { Accept: 'application/json', 'User-Agent': 'FDeli-Delivery-Demo/1.0' },
    signal: AbortSignal.timeout(REQUEST_TIMEOUT_MS),
  });
  if (!res.ok) {
    throw new Error(`OSRM Table HTTP ${res.status}`);
  }
  const body = (await res.json()) as {
    code?: string;
    distances?: Array<Array<number | null>>;
    durations?: Array<Array<number | null>>;
  };
  if (body.code !== 'Ok' || !Array.isArray(body.distances) || !Array.isArray(body.durations)) {
    throw new Error(`OSRM Table không hợp lệ: ${body.code || 'EMPTY'}`);
  }
  const distancesKm = body.distances.map((row) =>
    row.map((v) => {
      if (v === null || !Number.isFinite(v)) throw new Error('Không tìm thấy đường bộ nối hai điểm');
      return round2(v / 1000);
    }),
  );
  const durationsMinutes = body.durations.map((row) =>
    row.map((v) => {
      if (v === null || !Number.isFinite(v)) throw new Error('Không tìm thấy thời gian đường bộ');
      return Math.round((v / 60) * 10) / 10;
    }),
  );
  return { distancesKm, durationsMinutes, provider: 'OSRM' };
}

export async function fetchRoadRoute(waypoints: GeoPoint[]): Promise<RoadRouteResult> {
  if (waypoints.length < 2) {
    return {
      distanceKm: 0,
      durationMinutes: 0,
      legDistancesKm: [],
      legDurationsMinutes: [],
      geometry: waypoints,
      provider: 'OSRM',
    };
  }
  if (testTransport) {
    return testTransport.route(waypoints);
  }
  const key = cacheKey(waypoints);
  const cached = routeCache.get(key);
  if (cached) return cached;

  const geoBase = await discoverGeoService();
  if (geoBase) {
    const viaGeo = await routeViaGeoService(geoBase, waypoints);
    if (viaGeo) {
      cacheSet(routeCache, key, viaGeo);
      return viaGeo;
    }
  }
  try {
    const direct = await routeDirectOsrm(waypoints);
    cacheSet(routeCache, key, direct);
    return direct;
  } catch (err: any) {
    throw new ServiceUnavailableException({
      message: `Không thể tính khoảng cách đường bộ từ OSRM: ${err?.message || err}`,
      errorCode: 'ERR_ROUTING_UNAVAILABLE',
    });
  }
}

export async function fetchRoadMatrix(points: GeoPoint[]): Promise<RoadMatrixResult> {
  if (points.length < 2) {
    return {
      distancesKm: points.length === 1 ? [[0]] : [],
      durationsMinutes: points.length === 1 ? [[0]] : [],
      provider: 'OSRM',
    };
  }
  if (testTransport) {
    return testTransport.matrix(points);
  }
  const key = cacheKey(points);
  const cached = matrixCache.get(key);
  if (cached) return cached;

  const geoBase = await discoverGeoService();
  if (geoBase) {
    const viaGeo = await matrixViaGeoService(geoBase, points);
    if (viaGeo) {
      cacheSet(matrixCache, key, viaGeo);
      return viaGeo;
    }
  }
  try {
    const direct = await matrixDirectOsrm(points);
    cacheSet(matrixCache, key, direct);
    return direct;
  } catch (err: any) {
    throw new ServiceUnavailableException({
      message: `Không thể tính ma trận khoảng cách đường bộ từ OSRM: ${err?.message || err}`,
      errorCode: 'ERR_ROUTING_UNAVAILABLE',
    });
  }
}

/** Giới hạn điểm mỗi lần gọi /api/geo/matrix của Geocoding Service (OSRM công cộng: 100). */
export const MAX_MATRIX_POINTS = 50;

/**
 * Khoảng cách đường bộ từ mỗi điểm đi tới mỗi điểm đến: kết quả[i][j] = origins[i] -> destinations[j].
 * Gộp các điểm trùng tọa độ (tài xế cùng bưu cục, đơn cùng shop) và chia lượt để không vượt giới hạn.
 */
export async function fetchRoadDistances(origins: GeoPoint[], destinations: GeoPoint[]): Promise<number[][]> {
  const from = distinctPoints(origins);
  const to = distinctPoints(destinations);
  const km = from.points.map(() => new Array<number>(to.points.length).fill(NaN));
  const fromSize = Math.min(from.points.length, MAX_MATRIX_POINTS / 2);
  const toSize = MAX_MATRIX_POINTS - fromSize;
  for (let i = 0; i < from.points.length; i += fromSize) {
    const rows = from.points.slice(i, i + fromSize);
    for (let j = 0; j < to.points.length; j += toSize) {
      const cols = to.points.slice(j, j + toSize);
      const { distancesKm } = await fetchRoadMatrix([...rows, ...cols]);
      rows.forEach((_, r) => cols.forEach((__, c) => { km[i + r][j + c] = distancesKm[r][rows.length + c]; }));
    }
  }
  return from.index.map((r) => to.index.map((c) => km[r][c]));
}

function distinctPoints(points: GeoPoint[]): { points: GeoPoint[]; index: number[] } {
  const seen = new Map<string, number>();
  const unique: GeoPoint[] = [];
  const index = points.map((p) => {
    const key = cacheKey([p]);
    if (!seen.has(key)) seen.set(key, unique.push(p) - 1);
    return seen.get(key)!;
  });
  return { points: unique, index };
}
