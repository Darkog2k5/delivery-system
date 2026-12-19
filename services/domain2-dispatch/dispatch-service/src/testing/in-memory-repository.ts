/**
 * Bộ nhớ giả lập tối giản cho TypeORM Repository, chỉ dùng trong unit test (*.spec.ts).
 * Hỗ trợ các hàm mà DispatchService sử dụng: create, save, update, findOneBy, find, findBy, count, delete.
 */
export class InMemoryRepository<T extends Record<string, any>> {
  readonly rows: T[] = [];

  constructor(private readonly keyField: keyof T, private autoIncrement = false) {}

  private nextId = 1;

  create(partial: Partial<T>): T {
    return { ...(partial as T) };
  }

  async save(entity: T): Promise<T> {
    const now = new Date();
    if (this.autoIncrement && (entity[this.keyField] === undefined || entity[this.keyField] === null)) {
      (entity as any)[this.keyField] = this.nextId++;
    }
    const idx = this.rows.findIndex((r) => r[this.keyField] === entity[this.keyField]);
    if (!('createdAt' in entity) || !entity.createdAt) (entity as any).createdAt = now;
    (entity as any).updatedAt = now;
    if (idx >= 0) {
      this.rows[idx] = { ...this.rows[idx], ...entity };
      return { ...this.rows[idx] };
    }
    this.rows.push({ ...entity });
    return { ...entity };
  }

  async findOneBy(where: Partial<T>): Promise<T | null> {
    const found = this.rows.find((r) => matches(r, where));
    return found ? { ...found } : null;
  }

  async findBy(where: Partial<T>): Promise<T[]> {
    return this.rows.filter((r) => matches(r, where)).map((r) => ({ ...r }));
  }

  async find(options?: { where?: Partial<T> | Partial<T>[]; order?: Record<string, 'ASC' | 'DESC'> }): Promise<T[]> {
    const where = options?.where;
    let list = this.rows.filter((r) => {
      if (!where) return true;
      if (Array.isArray(where)) return where.some((w) => matches(r, w));
      return matches(r, where);
    });
    const order = options?.order;
    if (order) {
      const [field, dir] = Object.entries(order)[0];
      list = [...list].sort((a, b) => {
        const av = a[field];
        const bv = b[field];
        if (av === bv) return 0;
        const cmp = av > bv ? 1 : -1;
        return dir === 'DESC' ? -cmp : cmp;
      });
    }
    return list.map((r) => ({ ...r }));
  }

  async count(options?: { where?: Partial<T> }): Promise<number> {
    return (await this.find(options)).length;
  }

  /** Cập nhật một phần các bản ghi khớp điều kiện (giống Repository.update của TypeORM). */
  async update(criteria: Partial<T>, changes: Partial<T>): Promise<{ affected: number }> {
    let affected = 0;
    this.rows.forEach((r, i) => {
      if (matches(r, criteria)) {
        this.rows[i] = { ...r, ...changes, updatedAt: new Date() };
        affected++;
      }
    });
    return { affected };
  }

  async delete(criteria: Partial<T>): Promise<{ affected: number }> {
    const before = this.rows.length;
    for (let i = this.rows.length - 1; i >= 0; i--) {
      if (matches(this.rows[i], criteria)) this.rows.splice(i, 1);
    }
    return { affected: before - this.rows.length };
  }
}

function matches<T extends Record<string, any>>(row: T, where: Partial<T>): boolean {
  return Object.entries(where).every(([k, v]) => {
    if (v && typeof v === 'object' && '_type' in (v as any)) {
      // TypeORM FindOperator (In, MoreThan...) — hỗ trợ In() và Between()
      const op = v as any;
      if (op._type === 'in') return op._value.includes(row[k]);
      if (op._type === 'between') return row[k] >= op._value[0] && row[k] <= op._value[1];
      if (op._type === 'moreThanOrEqual') return row[k] >= op._value;
      return false;
    }
    return row[k] === v;
  });
}
