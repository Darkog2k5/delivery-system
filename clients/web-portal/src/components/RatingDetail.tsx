import { useMemo, useState } from 'react';
import { Star } from 'lucide-react';
import { fmtTime } from '../services/extendedApi';
import type { ShipperRatingSummary } from '../types/extended';
import { Empty, Pagination, usePaged } from './ui';

/**
 * UC14: điểm trung bình, phân bố sao và toàn bộ nhận xét (lọc theo số sao, phân trang).
 * Dùng cho tài xế (ẩn danh Shop — API không trả mã Shop/vận đơn) và cho Admin (hiện đủ).
 */
export function RatingDetail({ summary }: { summary: ShipperRatingSummary }) {
  const [starFilter, setStarFilter] = useState(0);
  const rows = useMemo(
    () => (starFilter ? summary.recent.filter((r) => r.stars === starFilter) : summary.recent),
    [summary.recent, starFilter],
  );
  const paged = usePaged(rows, 10, starFilter);

  if (summary.ratingCount === 0) return <Empty>Chưa có đánh giá nào.</Empty>;

  return (
    <div className="space-y-3 text-xs">
      <div className="flex items-center gap-4 rounded-xl border border-slate-200 bg-white p-3">
        <div className="text-center">
          <div className="flex items-center gap-1 text-3xl font-black text-amber-500">
            {summary.averageStars.toFixed(2)} <Star className="h-6 w-6 fill-amber-400" />
          </div>
          <div className="text-slate-500">{summary.ratingCount} lượt đánh giá</div>
        </div>
        <div className="flex-1 space-y-0.5">
          {[5, 4, 3, 2, 1].map((n) => {
            const count = Number(summary.distribution[n] || 0);
            const active = starFilter === n;
            return (
              <button
                key={n}
                type="button"
                title={active ? 'Bỏ lọc' : `Chỉ xem đánh giá ${n} sao`}
                onClick={() => setStarFilter(active ? 0 : n)}
                className={`flex w-full items-center gap-2 rounded px-1 ${active ? 'bg-amber-50 ring-1 ring-amber-300' : 'hover:bg-slate-50'}`}
              >
                <span className="w-6 text-left">{n}★</span>
                <div className="h-2 flex-1 rounded bg-slate-100">
                  <div className="h-2 rounded bg-amber-400" style={{ width: `${(count / summary.ratingCount) * 100}%` }} />
                </div>
                <span className="w-6 text-right">{count}</span>
              </button>
            );
          })}
        </div>
      </div>

      <div className="flex items-center justify-between text-slate-500">
        <span>{starFilter ? `Đang lọc ${starFilter} sao (${rows.length})` : 'Tất cả nhận xét'} · bấm vào thanh sao để lọc</span>
        {starFilter > 0 && (
          <button type="button" className="font-semibold text-spx-orange" onClick={() => setStarFilter(0)}>
            Bỏ lọc
          </button>
        )}
      </div>

      {rows.length === 0 ? (
        <Empty>Không có đánh giá {starFilter} sao.</Empty>
      ) : (
        <div className="divide-y divide-slate-100 rounded-xl border border-slate-200 bg-white">
          {paged.pageItems.map((r, i) => (
            <div key={`${r.ratedAt}-${i}`} className="p-3">
              <div className="flex items-center justify-between">
                <span className="flex items-center gap-0.5 font-bold text-amber-500">
                  {Array.from({ length: 5 }, (_, k) => (
                    <Star key={k} className={`h-3.5 w-3.5 ${k < r.stars ? 'fill-amber-400' : 'text-slate-300'}`} />
                  ))}
                </span>
                <span className="text-[10px] text-slate-400">{fmtTime(r.ratedAt)}</span>
              </div>
              <div className="mt-1 text-slate-700">{r.comment || <i className="text-slate-400">Không có nhận xét</i>}</div>
              {(r.customerCode || r.trackingCode) && (
                <div className="mt-0.5 font-mono text-[10px] text-slate-400">
                  {r.customerCode} · {r.trackingCode}
                </div>
              )}
            </div>
          ))}
        </div>
      )}
      <Pagination {...paged} onChange={paged.setPage} />
    </div>
  );
}
