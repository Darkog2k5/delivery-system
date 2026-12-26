import { ReactNode, useCallback, useEffect, useId, useState } from 'react';
import { X } from 'lucide-react';
import { ApiError } from '../services/api';
import { Dialog } from './Dialog';

export const inputCls = 'mt-1 w-full rounded-xl border border-slate-200 px-3 py-2 text-sm focus:border-spx-orange focus:outline-none';
export const btnPrimary =
  'inline-flex items-center justify-center gap-1.5 rounded-xl bg-spx-orange px-4 py-2 text-sm font-semibold text-white shadow-sm hover:bg-spx-dark disabled:opacity-50';
export const btnGhost =
  'inline-flex items-center justify-center gap-1.5 rounded-xl border border-slate-200 bg-white px-3 py-1.5 text-xs font-semibold text-slate-700 hover:bg-slate-50 disabled:opacity-50';
export const btnDanger =
  'inline-flex items-center justify-center gap-1.5 rounded-xl border border-rose-200 bg-rose-50 px-3 py-1.5 text-xs font-semibold text-rose-700 hover:bg-rose-100 disabled:opacity-50';

export function errMsg(err: unknown, fallback = 'Thao tác thất bại') {
  if (err instanceof ApiError) return err.errorCode ? `${err.message} (${err.errorCode})` : err.message;
  return fallback;
}

export function Card({ title, actions, children, className = '' }: { title?: ReactNode; actions?: ReactNode; children: ReactNode; className?: string }) {
  return (
    <section className={`rounded-2xl border border-slate-200 bg-white p-5 shadow-sm ${className}`}>
      {(title || actions) && (
        <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
          {title && <h2 className="text-base font-bold text-slate-900">{title}</h2>}
          {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
        </div>
      )}
      {children}
    </section>
  );
}

const TONES: Record<string, string> = {
  green: 'bg-emerald-100 text-emerald-700',
  amber: 'bg-amber-100 text-amber-700',
  red: 'bg-rose-100 text-rose-700',
  blue: 'bg-sky-100 text-sky-700',
  slate: 'bg-slate-100 text-slate-600',
  orange: 'bg-spx-light text-spx-orange',
};

export function Badge({ tone = 'slate', children }: { tone?: keyof typeof TONES | string; children: ReactNode }) {
  return <span className={`inline-flex rounded-full px-2 py-0.5 text-[11px] font-bold ${TONES[tone] || TONES.slate}`}>{children}</span>;
}

export function Alert({ kind, children, onClose }: { kind: 'error' | 'success' | 'info'; children: ReactNode; onClose?: () => void }) {
  const cls =
    kind === 'error'
      ? 'border-rose-200 bg-rose-50 text-rose-700'
      : kind === 'success'
        ? 'border-emerald-200 bg-emerald-50 text-emerald-700'
        : 'border-sky-200 bg-sky-50 text-sky-700';
  return (
    <div
      role={kind === 'error' ? 'alert' : 'status'}
      className={`flex items-start justify-between gap-3 rounded-xl border px-4 py-2.5 text-sm ${cls}`}
    >
      <div>{children}</div>
      {onClose && (
        <button type="button" onClick={onClose} aria-label="Đóng thông báo" className="opacity-60 hover:opacity-100">
          <X className="h-4 w-4" />
        </button>
      )}
    </div>
  );
}

export function Stat({ label, value, hint, tone = 'slate' }: { label: string; value: ReactNode; hint?: ReactNode; tone?: string }) {
  const color = tone === 'orange' ? 'text-spx-orange' : tone === 'green' ? 'text-emerald-600' : tone === 'red' ? 'text-rose-600' : 'text-slate-900';
  return (
    <div className="rounded-2xl border border-slate-200 bg-white p-4 shadow-sm">
      <div className="text-[11px] font-semibold uppercase tracking-wide text-slate-500">{label}</div>
      <div className={`mt-1 text-xl font-bold ${color}`}>{value}</div>
      {hint && <div className="mt-0.5 text-[11px] text-slate-500">{hint}</div>}
    </div>
  );
}

export function Tabs<T extends string>({ tabs, value, onChange }: { tabs: { key: T; label: ReactNode }[]; value: T; onChange: (k: T) => void }) {
  return (
    <div className="flex flex-wrap gap-1 rounded-2xl border border-slate-200 bg-white p-1 shadow-sm">
      {tabs.map((t) => (
        <button
          key={t.key}
          type="button"
          aria-pressed={value === t.key}
          onClick={() => onChange(t.key)}
          className={`rounded-xl px-3 py-1.5 text-xs font-semibold transition ${
            value === t.key ? 'bg-spx-orange text-white shadow-sm' : 'text-slate-600 hover:bg-slate-100'
          }`}
        >
          {t.label}
        </button>
      ))}
    </div>
  );
}

export function Modal({ title, onClose, children, wide }: { title: ReactNode; onClose: () => void; children: ReactNode; wide?: boolean }) {
  const titleId = useId();
  return (
    <Dialog labelledBy={titleId} onClose={onClose} closeOnBackdrop className="bg-slate-900/40">
      <div
        className={`max-h-[90vh] w-full overflow-y-auto rounded-2xl bg-white p-5 shadow-xl ${wide ? 'max-w-3xl' : 'max-w-md'}`}
      >
        <div className="mb-3 flex items-center justify-between">
          <h3 id={titleId} className="text-base font-bold text-slate-900">{title}</h3>
          <button type="button" onClick={onClose} aria-label="Đóng" className="text-slate-400 hover:text-slate-700">
            <X className="h-5 w-5" />
          </button>
        </div>
        {children}
      </div>
    </Dialog>
  );
}

export function Field({ label, children, hint }: { label: string; children: ReactNode; hint?: ReactNode }) {
  return (
    <label className="block">
      <span className="block text-[11px] font-semibold text-slate-500">{label}</span>
      {children}
      {hint && <span className="mt-0.5 block text-[11px] text-slate-400">{hint}</span>}
    </label>
  );
}

export function Empty({ children }: { children: ReactNode }) {
  return <div className="rounded-xl border border-dashed border-slate-200 p-6 text-center text-sm text-slate-500">{children}</div>;
}

/**
 * Phân trang phía client. Tự lùi về trang cuối khi danh sách co lại (xóa/lọc),
 * và về trang 1 khi `resetKey` đổi (đổi bộ lọc / sắp xếp).
 */
export function usePaged<T>(items: T[] | null | undefined, pageSize = 10, resetKey?: unknown) {
  const list = items ?? [];
  const [page, setPage] = useState(1);
  const totalPages = Math.max(1, Math.ceil(list.length / pageSize));
  useEffect(() => {
    setPage(1);
  }, [resetKey]);
  useEffect(() => {
    if (page > totalPages) setPage(totalPages);
  }, [page, totalPages]);
  const current = Math.min(page, totalPages);
  const pageItems = list.slice((current - 1) * pageSize, current * pageSize);
  return { page: current, setPage, totalPages, pageItems, total: list.length, pageSize };
}

export function Pagination({
  page,
  totalPages,
  total,
  pageSize,
  onChange,
}: {
  page: number;
  totalPages: number;
  total: number;
  pageSize: number;
  onChange: (p: number) => void;
}) {
  if (total <= pageSize) return null;
  const from = (page - 1) * pageSize + 1;
  const to = Math.min(page * pageSize, total);
  // Hiển thị tối đa 5 số trang quanh trang hiện tại.
  const start = Math.max(1, Math.min(page - 2, totalPages - 4));
  const pages = Array.from({ length: Math.min(5, totalPages) }, (_, i) => start + i);
  const btn = (active: boolean) =>
    `min-w-[2rem] rounded-lg px-2 py-1 text-xs font-semibold ${
      active ? 'bg-spx-orange text-white' : 'border border-slate-200 bg-white text-slate-600 hover:bg-slate-50'
    } disabled:opacity-40`;
  return (
    <div className="mt-3 flex flex-wrap items-center justify-between gap-2 text-xs text-slate-500">
      <span>
        {from}–{to} / {total}
      </span>
      <div className="flex items-center gap-1">
        <button type="button" className={btn(false)} disabled={page <= 1} aria-label="Trang trước" onClick={() => onChange(page - 1)}>
          ‹
        </button>
        {pages.map((p) => (
          <button key={p} type="button" className={btn(p === page)} aria-label={`Trang ${p}`} aria-current={p === page ? 'page' : undefined} onClick={() => onChange(p)}>
            {p}
          </button>
        ))}
        <button type="button" className={btn(false)} disabled={page >= totalPages} aria-label="Trang sau" onClick={() => onChange(page + 1)}>
          ›
        </button>
      </div>
    </div>
  );
}

/** Tải dữ liệu bất đồng bộ kèm trạng thái loading/error + hàm reload. */
export function useLoader<T>(fn: () => Promise<T>, deps: unknown[] = []) {
  const [data, setData] = useState<T | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // eslint-disable-next-line react-hooks/exhaustive-deps
  const reload = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setData(await fn());
    } catch (err) {
      setError(errMsg(err, 'Không tải được dữ liệu'));
    } finally {
      setLoading(false);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, deps);
  useEffect(() => {
    reload();
  }, [reload]);
  return { data, setData, loading, error, reload };
}
