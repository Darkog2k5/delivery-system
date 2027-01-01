"""Giữ mô hình đang phục vụ: bản gốc (đóng gói trong image) hoặc bản đã học thêm (lưu ở ETA_MODEL_DIR)."""
from __future__ import annotations

import json
import logging
import os
import threading
from pathlib import Path
from typing import Any, Dict, List, Optional

import joblib
import sklearn

from app.features import FEATURE_NAMES
from ml.retrain import NotEnoughData, retrain, split_feedback
from ml.train_eta_model import ARTIFACTS_DIR, METRICS_PATH, MODEL_PATH, model_file_content, train_and_save

log = logging.getLogger("uvicorn.error")
HISTORY_LIMIT = 20


class RetrainBusy(RuntimeError):
    pass


class ModelStore:
    def __init__(self, learned_dir: Optional[Path] = None) -> None:
        self.dir = learned_dir or Path(os.getenv("ETA_MODEL_DIR", str(ARTIFACTS_DIR / "learned")))
        self.model_path = self.dir / "model.joblib"
        self.history_path = self.dir / "history.json"
        self._lock = threading.Lock()
        self._running = False
        self._error: Optional[str] = None
        self.models: Dict[str, Any] = {}
        self.metrics: Dict[str, Any] = {}
        self.version = 0  # 0 = bản gốc
        self.history: List[Dict[str, Any]] = self._read_history()
        if not self._load_learned():
            self._load_base()

    # ---------------- Nạp mô hình ----------------
    def _load_base(self) -> None:
        if not MODEL_PATH.exists() or not METRICS_PATH.exists():
            train_and_save()
        self.models = joblib.load(MODEL_PATH)["models"]
        self.metrics = json.loads(METRICS_PATH.read_text(encoding="utf-8"))
        self.version = 0

    def _load_learned(self) -> bool:
        if not self.model_path.exists():
            return False
        try:
            saved = joblib.load(self.model_path)
            if saved["feature_names"] != FEATURE_NAMES or saved["sklearn_version"] != sklearn.__version__:
                log.warning("[eta] Bản đã học không khớp phiên bản mã nguồn, dùng lại bản gốc")
                return False
            self.models, self.metrics, self.version = saved["models"], saved["metrics"], saved["version"]
            return True
        except Exception as exc:  # noqa: BLE001 – file hỏng thì vẫn phải phục vụ được bằng bản gốc
            log.warning("[eta] Không đọc được bản đã học (%s), dùng lại bản gốc", exc)
            return False

    def _read_history(self) -> List[Dict[str, Any]]:
        try:
            return json.loads(self.history_path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return []

    def _write_history(self) -> None:
        self.dir.mkdir(parents=True, exist_ok=True)
        tmp = self.history_path.with_suffix(".tmp")
        tmp.write_text(json.dumps(self.history, ensure_ascii=False, indent=2), encoding="utf-8")
        os.replace(tmp, self.history_path)

    # ---------------- Học lại ----------------
    def status(self) -> Dict[str, Any]:
        return {
            "running": self._running,
            "error": self._error,
            "activeVersion": self.version,
            "history": list(reversed(self.history)),
        }

    def _acquire(self) -> None:
        with self._lock:
            if self._running:
                raise RetrainBusy("Mô hình đang được huấn luyện, vui lòng chờ xong rồi thử lại")
            self._running = True
            self._error = None

    def start_retrain(self, rows: List[Dict[str, Any]], source: str) -> None:
        split_feedback(rows)  # báo thiếu dữ liệu ngay, không đợi chạy nền
        self._acquire()
        threading.Thread(target=self._run, args=(rows, source), daemon=True).start()

    def _run(self, rows: List[Dict[str, Any]], source: str) -> None:
        try:
            result = retrain(self.models, rows)
            report = {"source": source, "comparedWithVersion": self.version, **result.report}
            if result.promoted:
                version = max([h.get("version") or 0 for h in self.history], default=0) + 1
                report["version"] = version
                metrics = {**(result.metrics or {}), "learning": report}
                self.dir.mkdir(parents=True, exist_ok=True)
                tmp = self.model_path.with_suffix(".tmp")
                joblib.dump(
                    {
                        **model_file_content(result.models, result.report["finishedAt"]),
                        "metrics": metrics,
                        "version": version,
                    },
                    tmp,
                )
                os.replace(tmp, self.model_path)
                self.models, self.metrics, self.version = result.models, metrics, version
            self.history = [*self.history, report][-HISTORY_LIMIT:]
            self._write_history()
        except Exception as exc:  # noqa: BLE001 – mô hình đang dùng không bị ảnh hưởng
            log.exception("[eta] Huấn luyện lại thất bại")
            self._error = f"Huấn luyện lại thất bại: {exc}"
        finally:
            self._running = False

    def reset(self) -> None:
        """Bỏ bản đã học, quay về bản gốc (lịch sử vẫn giữ)."""
        self._acquire()
        try:
            self._load_base()
            self.model_path.unlink(missing_ok=True)
        finally:
            self._running = False


__all__ = ["ModelStore", "NotEnoughData", "RetrainBusy"]
