import {
  approximateCoordinates,
  googleMapsDirectionsUrl,
  isInsideVietnam,
  optimizeRoute,
  pathLengthKm,
  routeAlgorithmName,
} from './geo';

/** Sinh ma trận khoảng cách đường bộ BẤT ĐỐI XỨNG (mô phỏng đường một chiều từ OSRM) tái lập được. */
function seededRoadMatrix(seed: number, size: number): number[][] {
  let x = seed;
  const rnd = () => {
    x = (x * 1103515245 + 12345) % 2147483648;
    return x / 2147483648;
  };
  const coords = Array.from({ length: size }, () => ({ x: rnd() * 15, y: rnd() * 15 }));
  return Array.from({ length: size }, (_, i) =>
    Array.from({ length: size }, (_, j) => {
      if (i === j) return 0;
      const base = Math.hypot(coords[i].x - coords[j].x, coords[i].y - coords[j].y);
      // Bất đối xứng (đường 1 chiều / vòng xoay): d(i->j) khác d(j->i)
      const oneWayFactor = 1.15 + rnd() * 0.45;
      return Math.round(base * oneWayFactor * 100) / 100;
    }),
  );
}

function permutations(arr: number[]): number[][] {
  if (arr.length <= 1) return [arr];
  return arr.flatMap((v, i) => permutations([...arr.slice(0, i), ...arr.slice(i + 1)]).map((p) => [v, ...p]));
}

describe('UC19 – OSRM road-matrix route optimisation', () => {
  it('geocodes deterministically and stays close to the district centre', () => {
    const a = approximateCoordinates('Quận 7', '25 Nguyễn Thị Thập');
    const b = approximateCoordinates('Quận 7', '25 Nguyễn Thị Thập');
    const c = approximateCoordinates('Quận 7', '90 Nguyễn Hữu Thọ');
    expect(a).toEqual(b);
    expect(a).not.toEqual(c);
    expect(Math.abs(a.lat - 10.734)).toBeLessThan(0.01);
    expect(Math.abs(a.lng - 106.7218)).toBeLessThan(0.01);
  });

  it('respects asymmetric one-way road distances in Held-Karp exact optimisation', () => {
    // Origin=0, Stop0=1, Stop1=2:
    // 0 -> 1 -> 2 = 2 + 3 = 5 km (đi xuôi chiều)
    // 0 -> 2 -> 1 = 2 + 9 = 11 km (ngược đường một chiều phải đi vòng)
    const matrix = [
      [0, 2, 2],
      [8, 0, 3],
      [4, 9, 0],
    ];
    const order = optimizeRoute(matrix, 2);
    expect(order).toEqual([0, 1]);
    expect(pathLengthKm(matrix, order)).toBe(5);
  });

  it('finds the exact optimum for small asymmetric road matrices (matches brute force)', () => {
    for (let seed = 1; seed <= 25; seed++) {
      const matrix = seededRoadMatrix(seed, 7); // 1 origin + 6 stops
      const order = optimizeRoute(matrix, 6);
      const got = pathLengthKm(matrix, order);
      const best = Math.min(...permutations([0, 1, 2, 3, 4, 5]).map((p) => pathLengthKm(matrix, p)));
      expect(got).toBeCloseTo(best, 9);
    }
    expect(routeAlgorithmName(6)).toContain('Held-Karp');
    expect(routeAlgorithmName(6)).toContain('OSRM');
  });

  it('never returns a longer route than the original order for long asymmetric routes (2-opt)', () => {
    for (let seed = 1; seed <= 20; seed++) {
      const stopCount = 14;
      const matrix = seededRoadMatrix(seed * 7, stopCount + 1);
      const order = optimizeRoute(matrix, stopCount);
      const identity = Array.from({ length: stopCount }, (_, i) => i);
      expect([...order].sort((a, b) => a - b)).toEqual(identity);
      expect(pathLengthKm(matrix, order)).toBeLessThanOrEqual(pathLengthKm(matrix, identity) + 1e-9);
    }
    expect(routeAlgorithmName(14)).toContain('2-opt');
    expect(routeAlgorithmName(14)).toContain('OSRM');
  });

  it('handles empty and single-stop routes', () => {
    expect(optimizeRoute([[0]], 0)).toEqual([]);
    expect(optimizeRoute([[0, 5], [5, 0]], 1)).toEqual([0]);
    expect(googleMapsDirectionsUrl({ lat: 10, lng: 106 }, [])).toBeNull();
  });

  it('builds a Google Maps directions link with waypoints', () => {
    const url = googleMapsDirectionsUrl({ lat: 10.1, lng: 106.1 }, [
      { lat: 10.2, lng: 106.2 },
      { lat: 10.3, lng: 106.3 },
    ])!;
    expect(url).toContain('origin=10.1%2C106.1');
    expect(url).toContain('destination=10.3%2C106.3');
    expect(url).toContain('waypoints=10.2%2C106.2');
  });

  it('rejects coordinates outside Vietnam', () => {
    expect(isInsideVietnam(10.77, 106.7)).toBe(true);
    expect(isInsideVietnam(48.85, 2.35)).toBe(false);
    expect(isInsideVietnam(NaN, 106)).toBe(false);
  });
});
