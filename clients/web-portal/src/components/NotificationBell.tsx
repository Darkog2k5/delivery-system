import { useEffect, useRef, useState } from 'react';
import { Bell, CheckCheck } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { extApi, fmtTime } from '../services/extendedApi';
import type { NotificationItem } from '../types/extended';

const POLL_MS = 15000;

const CATEGORY_LABEL: Record<string, string> = {
  ORDER_STATUS: 'Vận đơn',
  SHIPPER_TASK: 'Nhiệm vụ',
  COMPLAINT: 'Khiếu nại',
  RATING: 'Đánh giá',
  SETTLEMENT: 'Đối soát',
  PAYMENT: 'Thanh toán',
  COD: 'COD',
  SYSTEM: 'Hệ thống',
};

/** UC15: Chuông thông báo — đếm chưa đọc (polling), đánh dấu đã đọc từng mục / tất cả. */
export function NotificationBell({ userCode, role }: { userCode: string; role: string }) {
  const navigate = useNavigate();
  const [open, setOpen] = useState(false);
  const [unread, setUnread] = useState(0);
  const [items, setItems] = useState<NotificationItem[]>([]);
  const [loading, setLoading] = useState(false);
  const ref = useRef<HTMLDivElement>(null);

  const refreshCount = async () => {
    try {
      setUnread((await extApi.unreadCount()).unread);
    } catch {
      /* bỏ qua lỗi mạng tạm thời */
    }
  };

  useEffect(() => {
    refreshCount();
    const id = window.setInterval(refreshCount, POLL_MS);
    return () => window.clearInterval(id);
  }, [userCode]);

  useEffect(() => {
    const onClick = (e: MouseEvent) => {
      if (ref.current && !ref.current.contains(e.target as Node)) setOpen(false);
    };
    document.addEventListener('mousedown', onClick);
    return () => document.removeEventListener('mousedown', onClick);
  }, []);

  const toggle = async () => {
    const next = !open;
    setOpen(next);
    if (next) {
      setLoading(true);
      try {
        setItems(await extApi.myNotifications());
      } finally {
        setLoading(false);
      }
    }
  };

  const markOne = async (n: NotificationItem) => {
    if (!n.isRead) {
      try {
        await extApi.markRead(n.notificationId);
        setItems((list) => list.map((x) => (x.notificationId === n.notificationId ? { ...x, isRead: true } : x)));
        setUnread((u) => Math.max(0, u - 1));
      } catch {
        /* ignore */
      }
    }
    if (n.trackingCode) {
      setOpen(false);
      if (role === 'ROLE_SHIPPER') navigate('/shipper');
      else navigate(`/track?code=${encodeURIComponent(n.trackingCode)}`);
    }
  };

  const markAll = async () => {
    await extApi.markAllRead();
    setItems((list) => list.map((x) => ({ ...x, isRead: true })));
    setUnread(0);
  };

  return (
    <div className="relative" ref={ref}>
      <button
        type="button"
        onClick={toggle}
        title="Thông báo"
        aria-label={unread > 0 ? `Thông báo, ${unread > 99 ? '99+' : unread} chưa đọc` : 'Thông báo'}
        aria-expanded={open}
        className="relative rounded-lg p-2 text-slate-600 hover:bg-slate-100"
        data-testid="notification-bell"
      >
        <Bell className="h-5 w-5" />
        {unread > 0 && (
          <span className="absolute -right-0.5 -top-0.5 flex h-4 min-w-[16px] items-center justify-center rounded-full bg-spx-dark px-1 text-[10px] font-bold text-white">
            {unread > 99 ? '99+' : unread}
          </span>
        )}
      </button>
      {open && (
        <div className="absolute right-0 z-50 mt-2 w-[22rem] overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-xl">
          <div className="flex items-center justify-between border-b border-slate-100 px-4 py-2.5">
            <span className="text-sm font-bold text-slate-900">Thông báo</span>
            <button
              type="button"
              onClick={markAll}
              disabled={unread === 0}
              className="inline-flex items-center gap-1 text-xs font-semibold text-spx-dark disabled:text-slate-300"
            >
              <CheckCheck className="h-3.5 w-3.5" /> Đọc tất cả
            </button>
          </div>
          <div className="max-h-96 overflow-y-auto">
            {loading && <div className="p-4 text-center text-xs text-slate-500">Đang tải…</div>}
            {!loading && items.length === 0 && <div className="p-6 text-center text-xs text-slate-500">Chưa có thông báo nào</div>}
            {items.map((n) => (
              <button
                key={n.notificationId}
                type="button"
                onClick={() => markOne(n)}
                className={`block w-full border-b border-slate-50 px-4 py-2.5 text-left hover:bg-slate-50 ${n.isRead ? '' : 'bg-spx-light/50'}`}
              >
                <div className="flex items-center gap-2">
                  {!n.isRead && <span className="h-2 w-2 shrink-0 rounded-full bg-spx-dark" />}
                  <span className="truncate text-xs font-semibold text-slate-900">{n.title}</span>
                </div>
                <div className="mt-0.5 line-clamp-2 text-[11px] text-slate-600">{n.message}</div>
                <div className="mt-1 flex gap-2 text-[10px] text-slate-500">
                  <span>{CATEGORY_LABEL[n.category] || n.category}</span>
                  <span>·</span>
                  <span>{fmtTime(n.createdAt)}</span>
                </div>
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
