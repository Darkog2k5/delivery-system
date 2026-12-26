import { useState } from 'react';
import { Check, Copy, Download, KeyRound } from 'lucide-react';
import { Dialog } from './Dialog';

interface Props {
  codes: string[];
  userCode: string;
  /** Tiêu đề phụ, ví dụ "Tài khoản vừa được tạo" hoặc "Bộ mã mới thay thế bộ cũ" */
  subtitle?: string;
  onDone: () => void;
}

/**
 * Hiển thị bộ mã khôi phục mật khẩu một lần duy nhất.
 * Người dùng phải xác nhận đã lưu mã thì mới đóng được.
 */
export function RecoveryCodesModal({ codes, userCode, subtitle, onDone }: Props) {
  const [saved, setSaved] = useState(false);
  const [copied, setCopied] = useState(false);

  const text = [
    'FDeli - Ma khoi phuc mat khau',
    `Tai khoan: ${userCode}`,
    `Tao luc: ${new Date().toLocaleString('vi-VN')}`,
    '',
    ...codes.map((c, i) => `${i + 1}. ${c}`),
    '',
    'Moi ma chi dung duoc mot lan. Hay cat giu o noi an toan.',
  ].join('\n');

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(text);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      setCopied(false);
    }
  };

  const download = () => {
    const url = URL.createObjectURL(new Blob([text], { type: 'text/plain;charset=utf-8' }));
    const a = document.createElement('a');
    a.href = url;
    a.download = `fdeli-ma-khoi-phuc-${userCode}.txt`;
    a.click();
    URL.revokeObjectURL(url);
  };

  return (
    <Dialog label="Mã khôi phục mật khẩu" className="bg-slate-900/60 backdrop-blur-sm">
      <div className="w-full max-w-md rounded-2xl bg-white p-6 shadow-xl">
        <div className="flex items-center gap-2 text-spx-orange">
          <KeyRound className="h-5 w-5" />
          <h2 className="text-lg font-bold text-slate-900">Mã khôi phục mật khẩu</h2>
        </div>
        {subtitle && <p className="mt-1 text-xs font-semibold text-slate-500">{subtitle}</p>}
        <p className="mt-3 rounded-xl border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">
          Khi quên mật khẩu, bạn dùng <b>một</b> trong các mã dưới đây để đặt lại. Mỗi mã chỉ dùng được một lần.
          Mã <b>chỉ hiển thị lần này</b> — hãy sao chép hoặc tải về và cất giữ cẩn thận.
        </p>

        <ol className="mt-4 grid grid-cols-2 gap-2">
          {codes.map((code, i) => (
            <li
              key={code}
              className="flex items-center gap-2 rounded-lg border border-slate-200 bg-slate-50 px-3 py-2 font-mono text-sm font-bold tracking-wider text-slate-800"
            >
              <span className="w-4 text-right text-[10px] font-semibold text-slate-400">{i + 1}</span>
              {code}
            </li>
          ))}
        </ol>

        <div className="mt-4 grid grid-cols-2 gap-2">
          <button
            type="button"
            onClick={copy}
            className="flex items-center justify-center gap-1.5 rounded-xl border border-slate-200 py-2 text-xs font-bold text-slate-700 hover:border-spx-orange hover:text-spx-orange"
          >
            {copied ? <Check className="h-4 w-4 text-emerald-600" /> : <Copy className="h-4 w-4" />}
            {copied ? 'Đã sao chép' : 'Sao chép'}
          </button>
          <button
            type="button"
            onClick={download}
            className="flex items-center justify-center gap-1.5 rounded-xl border border-slate-200 py-2 text-xs font-bold text-slate-700 hover:border-spx-orange hover:text-spx-orange"
          >
            <Download className="h-4 w-4" /> Tải về (.txt)
          </button>
        </div>

        <label className="mt-4 flex cursor-pointer items-start gap-2 text-xs font-semibold text-slate-700">
          <input
            type="checkbox"
            checked={saved}
            onChange={(e) => setSaved(e.target.checked)}
            className="mt-0.5 h-4 w-4 accent-spx-orange"
          />
          Tôi đã lưu các mã khôi phục ở nơi an toàn
        </label>

        <button
          type="button"
          disabled={!saved}
          onClick={onDone}
          className="mt-4 w-full rounded-xl bg-spx-orange py-2.5 text-sm font-bold text-white transition hover:bg-spx-dark disabled:cursor-not-allowed disabled:opacity-50"
        >
          Tiếp tục
        </button>
      </div>
    </Dialog>
  );
}
