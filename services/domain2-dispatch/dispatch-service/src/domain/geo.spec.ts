import {
  approximateCoordinates,
  googleMapsDirectionsUrl,
  haversineKm,
  isInsideVietnam,
  optimizeOrder,
  optimizeRoute,
  orderLengthKm,
  pathLengthKm,
  routeAlgorithmName,
} from './geo';

/** Sinh điểm giả ngẫu nhiên tái lập được quanh TP.HCM. */
function seededPoints(seed: number, n: number) {
  let x = seed;
  const rnd = () => {
    x = (x * 1103515245 + 12345) % 2147483648;
    return x / 2147483648;
  };
  return Array.from({ length: n }, () => ({ lat: 10.7 + rnd() * 0.15, lng: 106.6 + rnd() * 0.15 }));
}

function permutations(arr: number[]): number[][] {
  if (arr.length <= 1) return [arr];
  return arr.flatMap((v, i) => permutations([...arr.slice(0, i), ...arr.slice(i + 1)]).map((p) => [v, ...p]));
}

describe('UC19 – geo & route optimisation', () => {
  it('computes Haversine distance Quận 1 -> TP. Thủ Đức around 10 km', () => {
    const d = haversineKm({ lat: 10.7769, lng: 106.7009 }, { lat: 10.8494, lng: 106.7537 });
    expect(d).toBeGreaterThan(9);
    expect(d).toBeLessThan(11);
  });

  it('geocodes deterministically and stays close to the district centre', () => {
    const a = approximateCoordinates('Quận 7', '25 Nguyễn Thị Thập');
    const b = approximateCoordinates('Quận 7', '25 Nguyễn Thị Thập');
    const c = approximateCoordinates('Quận 7', '90 Nguyễn Hữu Thọ');
    expect(a).toEqual(b);
    expect(a).not.toEqual(c);
    expect(haversineKm(a, { lat: 10.734, lng: 106.7218 })).toBeLessThan(1);
  });

  it('optimised order is never longer than the original order and visits every stop once', () => {
    const origin = { lat: 10.7769, lng: 106.7009 }; // HUB-Q1
    // Thứ tự gốc cố ý đi zig-zag: Thủ Đức -> Quận 5 -> Bình Thạnh -> Quận 7 -> Gò Vấp
    const points = [
      { lat: 10.8494, lng: 106.7537 },
      { lat: 10.754, lng: 106.6634 },
      { lat: 10.8106, lng: 106.7091 },
      { lat: 10.734, lng: 106.7218 },
      { lat: 10.8387, lng: 106.6653 },
    ];
    const order = optimizeRoute(origin, points);
    expect([...order].sort()).toEqual([0, 1, 2, 3, 4]);
    const optimised = pathLengthKm(origin, order.map((i) => points[i]));
    const naive = pathLengthKm(origin, points);
    expect(optimised).toBeLessThan(naive * 0.85);
  });

  it('finds the exact optimum for small routes (matches brute force)', () => {
    const origin = { lat: 10.7769, lng: 106.7009 };
    for (let seed = 1; seed <= 25; seed++) {
      const points = seededPoints(seed, 6);
      const order = optimizeRoute(origin, points);
      const got = pathLengthKm(origin, order.map((i) => points[i]));
      const best = Math.min(...permutations([0, 1, 2, 3, 4, 5]).map((p) => pathLengthKm(origin, p.map((i) => points[i]))));
      expect(got).toBeCloseTo(best, 9);
    }
    expect(routeAlgorithmName(6)).toContain('Held-Karp');
  });

  it('never returns a longer route than the original order for long routes', () => {
    const origin = { lat: 10.7769, lng: 106.7009 };
    for (let seed = 1; seed <= 20; seed++) {
      const points = seededPoints(seed * 7, 14);
      const order = optimizeRoute(origin, points);
      expect([...order].sort((a, b) => a - b)).toEqual(points.map((_, i) => i));
      expect(pathLengthKm(origin, order.map((i) => points[i]))).toBeLessThanOrEqual(pathLengthKm(origin, points) + 1e-9);
    }
    expect(routeAlgorithmName(14)).toContain('2-opt');
  });

  it('handles one-way streets: optimal for short routes, never worse than the original for long ones', () => {
    // Ma trận không đối xứng: chiều về dài hơn hẳn chiều đi
    const asymmetric = (seed: number, n: number) => {
      let x = seed;
      const next = () => (x = (x * 16807) % 2147483647) / 2147483647;
      return Array.from({ length: n + 1 }, (_, i) => Array.from({ length: n + 1 }, (_, j) => (i === j ? 0 : 1 + next() * 20)));
    };
    for (let seed = 1; seed <= 25; seed++) {
      const small = asymmetric(seed, 6);
      const best = Math.min(...permutations([0, 1, 2, 3, 4, 5]).map((p) => orderLengthKm(small, p)));
      expect(orderLengthKm(small, optimizeOrder(small))).toBeCloseTo(best, 9);

      const large = asymmetric(seed, 20);
      const identity = Array.from({ length: 20 }, (_, i) => i);
      const order = optimizeOrder(large);
      expect([...order].sort((a, b) => a - b)).toEqual(identity);
      expect(orderLengthKm(large, order)).toBeLessThanOrEqual(orderLengthKm(large, identity) + 1e-9);
    }
  });

  it('handles empty and single-stop routes', () => {
    expect(optimizeRoute({ lat: 10, lng: 106 }, [])).toEqual([]);
    expect(optimizeRoute({ lat: 10, lng: 106 }, [{ lat: 10.1, lng: 106.1 }])).toEqual([0]);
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
