"""Экспорт модели лиц для телефона.

Пишет app/src/main/assets/face.onnx — InceptionResnetV1 из facenet-pytorch
(лицензия MIT), вход [1,3,160,160] RGB с нормировкой (x-127.5)/128, выход —
512-мерный эмбеддинг лица. `FaceEmbedder.kt` повторяет этот препроцессинг и
нормирует выход до единичной длины.

Зачем ONNX в git: сборка APK не должна требовать torch, как и у CLIP-модели.

Запуск:

    cd calibration
    uv venv .venv -p 3.10
    VIRTUAL_ENV=.venv uv pip install --index-strategy unsafe-best-match \
      --extra-index-url https://download.pytorch.org/whl/cpu \
      torch torchvision facenet-pytorch onnx onnxruntime numpy
    .venv/bin/python export_face.py ../app/src/main/assets
"""
import sys
from pathlib import Path

import numpy as np
import onnxruntime as ort
import torch
from facenet_pytorch import InceptionResnetV1

SIZE = 160


def main(assets: Path) -> None:
    assets.mkdir(parents=True, exist_ok=True)
    # facenet-pytorch хранит веса vggface2 в старом (не-zip) формате. torch ≥2.6
    # грузит их с weights_only=True и падает на legacy-формате. Один раз
    # пересохраняем кэш в новом формате — дальше грузится штатно, без
    # отключения проверок на каждом запуске.
    _resave_legacy_cache("20180402-114759-vggface2.pt")
    model = InceptionResnetV1(pretrained="vggface2").eval()

    onnx_path = assets / "face.onnx"
    dummy = torch.rand(1, 3, SIZE, SIZE)
    torch.onnx.export(
        model, dummy, str(onnx_path),
        input_names=["image"], output_names=["embedding"],
        opset_version=17, dynamo=False,
    )

    # Сверка ONNX с torch на одном входе.
    with torch.no_grad():
        ref = model(dummy).numpy()
    got = ort.InferenceSession(str(onnx_path)).run(None, {"image": dummy.numpy()})[0]
    diff = float(np.abs(ref - got).max())
    print(f"face.onnx written, max abs diff torch vs onnx = {diff:.2e}")
    assert diff < 1e-3, "ONNX расходится с torch"


def _resave_legacy_cache(filename: str) -> None:
    """Пересохраняет закэшированный чекпойнт facenet в новый zip-формат."""
    cache = Path(torch.hub.get_dir()).parent / "checkpoints" / filename
    if not cache.exists():
        return  # ещё не скачан — facenet сам скачает, формат может быть новый
    try:
        torch.load(cache)  # уже новый формат — ничего не делаем
    except Exception:
        with torch.serialization.safe_globals([]):
            state = torch.load(cache, weights_only=False)
        torch.save(state, cache)


if __name__ == "__main__":
    main(Path(sys.argv[1] if len(sys.argv) > 1 else "../app/src/main/assets"))
