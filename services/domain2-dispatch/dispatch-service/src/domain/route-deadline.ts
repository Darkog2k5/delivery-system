import { optimizeRoute } from './geo';

/** Delivery windows end at the end of the day in Vietnam. */
export function parseEtaDeadline(value: string | null | undefined): Date | null {
  if (!value || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return null;
  const date = new Date(`${value}T23:59:59+07:00`);
  return Number.isFinite(date.getTime()) ? date : null;
}

/** Earlier deadlines first, then optimize each group using the directed OSRM matrix. */
export function optimizeRouteByDeadline(distancesKm: number[][], deadlines: (string | null | undefined)[]): number[] {
  const groups = new Map<string, number[]>();
  deadlines.forEach((date, index) => {
    const key = parseEtaDeadline(date) ? date! : '9999-12-31';
    groups.set(key, [...(groups.get(key) ?? []), index]);
  });
  let origin = 0;
  const sequence: number[] = [];
  for (const [, indexes] of [...groups.entries()].sort(([a], [b]) => a.localeCompare(b))) {
    const nodes = [origin, ...indexes.map((index) => index + 1)];
    const matrix = nodes.map((from) => nodes.map((to) => distancesKm[from][to]));
    for (const localIndex of optimizeRoute(matrix, indexes.length)) {
      const index = indexes[localIndex];
      sequence.push(index);
      origin = index + 1;
    }
  }
  return sequence;
}
