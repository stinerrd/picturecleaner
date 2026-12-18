# CLAUDE.md — PictureCleaner

Android-приложение: находит в мессенджерных папках сгенерированные картинки
(открытки «Доброе утро», AI-арт, мемы), переносит их в карантин для просмотра и
удаляет разом. Настоящие фото и документы не трогает.

## Как работает

- Источники (`files/Sources.kt`): в `Android/media/com.whatsapp/.../Media` и
  `Android/media/com.whatsapp.w4b/.../Media` (WhatsApp Business) — разделы
  `Images`, `Video`, `Animated Gifs`; плюс
  `Pictures|Movies/Viber`, `Pictures|Movies/Telegram`, `Pictures/ChatGPT`.
  `DCIM/Camera` и скриншоты не сканируются намеренно.
- `Private` (медиа заблокированных чатов) и `Sent` (отправленное самим
  владельцем) в любом разделе `WhatsApp <...>` по умолчанию исключены
  (`Sources.isExcluded`). Каждую папку включает свой переключатель
  (`SourceScope`, ключи `includePrivate` / `includeSent` в prefs `settings`).
  Выключил переключатель — `purgeExcluded` возвращает файлы этой папки из
  карантина на место и стирает запись, метку и кэш миниатюр; при запуске то же.
- Закрытые чаты, до которых вообще можно добраться, есть только у WhatsApp и
  WhatsApp Business (`Private`). Секретные чаты Telegram, скрытые чаты Viber и
  Signal хранят медиа во внутренней памяти приложения — без root недоступно.
  Новый мессенджер с такой папкой добавляется в `Sources.lockedChatFolders`.
  Переключатель закрытых чатов показывается, только если там есть медиа
  (`Sources.hasLockedChatMedia`, проверка при каждом `onResume`) или он уже включён.
- Файлы из `Private` уходят не в общий карантин, а в
  `Pictures/.PictureCleanerPrivate` с `.nomedia`, и MediaScanner для них и
  для их исходного пути не вызывается (`Quarantine.rescan`): закрытый чат в
  Галерее появляться не должен. `Sent` идёт в обычный карантин.
- Классификатор: MobileCLIP2-S0, эмбеддинг каждой картинки хранится в
  `images.embedding` (512 float, little-endian). Старт — zero-shot по трём
  группам промптов (photo / generated / document): балл = вероятность
  `generated`, плюс `document`, если включена настройка «скриншоты, флаеры,
  меню, документы — тоже мусор».
- Дообучение на телефоне (`Ranker`, `LogisticRegression`): «Удалить» пишет
  метку junk, «Вернуть» — keep в таблицу `labels`; метка переживает удаление
  файла. После каждого решения регрессия переобучается и все баллы
  пересчитываются по сохранённым эмбеддингам без прогона CLIP. Вес персональной
  модели n/(n+100) от числа меток, включается от 10 меток каждого класса.
- Сольные селфи владельца (`classify/Faces`, переключатель `scanCamera`, по
  умолчанию выкл): в `DCIM/Camera` фото с ровно одним лицом, совпавшим с
  эталоном «я», заносятся в `images` с `ownerSolo = true` и попадают в
  кандидаты **по лицевому правилу**, мимо CLIP-ранкера (но CLIP-эмбеддинг у них
  считается — чтобы «Удалить»/«Вернуть» дообучало общую модель). Лиц не одно
  или лицо чужое — не кандидат. Детекция лиц — ML Kit (оффлайн), эмбеддинг —
  `face.onnx` (InceptionResnetV1, 160×160, `(x-127.5)/128`, косинус к `owner_faces`,
  порог `selfieThreshold`, по умолчанию 0.5). Эталон «я» набирается
  авто-кластеризацией частых лиц камеры (`enroll`, диалог «это ты?») и хранится
  в `owner_faces`. Сольные селфи исключаются из образцов «оставить». Выключил
  переключатель — `purgeOwnerSolo` возвращает их из карантина и забывает. Нет
  `face.onnx` (`Faces.available`) — функция недоступна, приложение не падает.
  Не-сольные фото камеры пишутся в `checked_photos` (path + mtime): повторный
  скан не гоняет по ним ML Kit + ONNX заново, пока файл не изменился. Сольные
  там не лежат (они в `images`). Ре-зачисление «это я» и `purgeOwnerSolo` чистят
  этот кэш, чтобы камера пересмотрелась с новыми эталонами.
- Образцы «оставить» из `DCIM/Camera` (`Sources.referenceFolder`): при проверке
  до 300 случайных фото камеры получают метку keep. Без них модель училась на
  «удалённые открытки против фото самолётов» и поднимала семейные фото до
  0.5–0.8 (57 из 100 контрольных фото камеры выше 0.5; с образцами — 3).
  Сами фото камеры кандидатами не бывают.
- Видео: эмбеддинг = среднее нормированных эмбеддингов трёх кадров (10/50/90 %
  длительности, `MediaMetadataRetriever`). Видео и картинки идут в одну модель,
  один карантин и одни метки. Превью в сетке — `coil-video`, просмотр —
  `VideoView`.
- Эмбеддинг досчитывается перед удалением (`withEmbeddings`): после удаления
  файла метку уже не получить.
- «Поделиться → В мусор (Чистка)» из Галереи (`ShareActivity`): файл по
  `MediaStore.DATA` уходит в карантин и сразу получает метку junk. Исключённые
  папки не принимаются. Обучение и пересчёт общие с главным экраном —
  `classify/Scoring` (один на процесс, под замком).
- Порог по умолчанию 0.8 (ключ `threshold_v2`): ниже ещё попадаются настоящие фото.
- Карантин — физический перенос в `Pictures/PictureCleaner` (виден в Галерее
  альбомом). Исходный путь хранится в Room, «Вернуть» кладёт файл обратно и
  помечает `KEPT` — повторное сканирование такие файлы не трогает.
- Удаление — насовсем (`File.delete` + MediaScanner), без корзины Samsung.
- Нужно разрешение `MANAGE_EXTERNAL_STORAGE`: без него в `Android/media` не
  переносить. Приложение личное, в Play не публикуется.

## Языки

Строки только в ресурсах: `values` (английский, он же запасной), `values-ru`,
`values-de`. Новая строка добавляется во все три файла; в Kotlin текста нет.
Размеры файлов — `Formatter.formatShortFileSize`, единицы локализует система.

## Лицензии

Репозиторий публичный. Код — MIT (`LICENSE`). Веса в `assets/` — производная
модели Apple MobileCLIP2-S0 под Apple ML Research Model License
(`LICENSE-MODEL`, только некоммерческие исследования). При замене или
переэкспорте модели обновить раздел License в `README.md` и `LICENSE-MODEL`.
Личные пути и данные в коммитах не оставлять.

## Модель

`app/src/main/assets/clip_visual.onnx` и `clip_text.json` собираются скриптом и
лежат в git, чтобы сборка APK не требовала torch:

```bash
cd calibration
uv venv .venv -p 3.10
VIRTUAL_ENV=.venv uv pip install --index-strategy unsafe-best-match \
  --extra-index-url https://download.pytorch.org/whl/cpu \
  torch torchvision open_clip_torch onnx onnxruntime pillow numpy
.venv/bin/python score.py data out          # калибровка: баллы + контактные листы
.venv/bin/python export.py ../app/src/main/assets data/<любая картинка>
```

Промпты живут в `calibration/score.py`; `export.py` берёт их оттуда. Изменил
промпты — перезапусти оба скрипта. `ClipScorer` (Kotlin) повторяет формулу
`score.py`: logit scale 100, softmax по всем промптам, сумма по группе.
Вход модели: RGB 0..1 без нормализации, короткая сторона 256, центр-кроп 256.

`calibration/data` и `out` — личные картинки с телефона, в git не попадают.

Модель лиц `app/src/main/assets/face.onnx` (для сольных селфи) собирается
`calibration/export_face.py` из InceptionResnetV1 (facenet-pytorch, лицензия
MIT). Вход [1,3,160,160] RGB, нормировка `(x-127.5)/128`, выход 512-d;
`FaceEmbedder.kt` повторяет препроцессинг и нормирует выход. Загрузка весов
facenet распаковывает pickle — запускать только из доверенного окружения.

В отличие от CLIP-модели, `face.onnx` **не лежит в git** (90 МБ, `.gitignore`):
перед сборкой APK с селфи-функцией его надо собрать скриптом. Без него
приложение собирается и работает, но функция сольных селфи скрыта
(`Faces.available`).

## Сборка и установка

```bash
export JAVA_HOME=<path-to-jdk-17>
./gradlew testDebugUnitTest assembleDebug
```

В WSL USB недоступен — установка через `adb.exe` Windows:

```bash
ADBW=/mnt/c/path/to/platform-tools/adb.exe
cp app/build/outputs/apk/debug/app-debug.apk /mnt/c/Temp/picturecleaner-debug.apk
"$ADBW" install -r 'C:\Temp\picturecleaner-debug.apk'
"$ADBW" shell appops set de.drepp.picturecleaner MANAGE_EXTERNAL_STORAGE allow
```

В цикле `while read` вызывай `adb.exe` с `</dev/null` — иначе он съедает stdin.
