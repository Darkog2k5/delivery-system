import { ReactNode, useEffect, useRef } from 'react';

const FOCUSABLE =
  'a[href], button:not([disabled]), input:not([disabled]):not([type="hidden"]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

/** Các hộp thoại đang mở; chỉ hộp thoại trên cùng nhận phím Esc và Tab. */
const openDialogs: HTMLElement[] = [];

interface Props {
  /** Tên hộp thoại cho trình đọc màn hình. Dùng `labelledBy` nếu đã có tiêu đề với id. */
  label?: string;
  labelledBy?: string;
  /** Bỏ trống nếu người dùng buộc phải hoàn tất thao tác mới được đóng. */
  onClose?: () => void;
  closeOnBackdrop?: boolean;
  className?: string;
  children: ReactNode;
}

/**
 * Lớp phủ hộp thoại dùng chung (WCAG 2.1 AA): đưa focus vào hộp thoại khi mở, giữ Tab bên trong,
 * đóng bằng Esc và trả focus về phần tử trước đó khi đóng.
 */
export function Dialog({ label, labelledBy, onClose, closeOnBackdrop = false, className = '', children }: Props) {
  const ref = useRef<HTMLDivElement>(null);
  const onCloseRef = useRef(onClose);
  onCloseRef.current = onClose;

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    const previous = document.activeElement as HTMLElement | null;
    openDialogs.push(dialog);
    if (!dialog.contains(document.activeElement)) {
      const field = dialog.querySelector<HTMLElement>('input:not([disabled]), select:not([disabled]), textarea:not([disabled])');
      (field ?? dialog).focus();
    }

    const onKeyDown = (e: KeyboardEvent) => {
      if (openDialogs[openDialogs.length - 1] !== dialog) return;
      if (e.key === 'Escape' && !e.isComposing && onCloseRef.current) {
        e.preventDefault();
        onCloseRef.current();
        return;
      }
      if (e.key !== 'Tab') return;
      const items = Array.from(dialog.querySelectorAll<HTMLElement>(FOCUSABLE)).filter((el) => el.getClientRects().length > 0);
      if (items.length === 0) {
        e.preventDefault();
        return;
      }
      const first = items[0];
      const last = items[items.length - 1];
      const active = document.activeElement;
      const outside = !dialog.contains(active) || active === dialog;
      if (e.shiftKey && (active === first || outside)) {
        e.preventDefault();
        last.focus();
      } else if (!e.shiftKey && (active === last || !dialog.contains(active))) {
        e.preventDefault();
        first.focus();
      }
    };

    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('keydown', onKeyDown);
      openDialogs.splice(openDialogs.indexOf(dialog), 1);
      if (previous?.isConnected) previous.focus();
    };
  }, []);

  return (
    <div
      ref={ref}
      role="dialog"
      aria-modal="true"
      aria-label={label}
      aria-labelledby={labelledBy}
      tabIndex={-1}
      className={`fixed inset-0 z-50 flex items-center justify-center p-4 focus:outline-none ${className}`}
      onClick={closeOnBackdrop ? (e) => e.target === e.currentTarget && onClose?.() : undefined}
    >
      {children}
    </div>
  );
}
