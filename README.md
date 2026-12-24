<p align="center">
  <img src="docs/icon.png" width="128" height="128" alt="KomaDrift Icon" />
</p>

<h1 align="center">KomaDrift</h1>

<p align="center">
  Компактная Android-читалка манги и ранобэ (120 Гц, оффлайн-режим, категории, вход на сайты и онлайн-обновления из GitHub Releases)
</p>

## Возможности

- **Компактный 3-колоночный интерфейс** и **поддержка 120 Гц / 144 Гц**
- **Языки:** Русский и Английский (`Все (RU + EN)`, `Русский`, `English`)
- **Выбор сайтов галочками** в меню и прямо в каталоге
- **Гостевой режим + вход в аккаунт** (встроенный WebView с сохранением cookies/токенов + прямой вход / Bearer-токен)
- **Оффлайн-режим:** скачивание глав манги и ранобэ на устройство, очередь загрузок, чтение без интернета
- **Категории библиотеки:** `Читаю`, `В планах`, `Прочитано`, `Брошено` + фильтр `Манга / Ранобэ / Оффлайн`
- **Читалка манги:** Вебтун (вертикальная лента), Слева направо, Справа налево (манга), зум щипком и двойным тапом
- **Читалка ранобэ:** размер шрифта (`A-` / `A+`), темы (`Тёмная`, `Сепия`, `Светлая`), сохранение прогресса
- **Онлайн-обновления через GitHub Releases:** автоматическая и ручная проверка новых версий, скачивание APK с прогрессом и установка прямо из приложения

## Поддерживаемые источники

### Манга
| Сайт | Язык | Особенности |
|---|---|---|
| **MangaLib** | RU | Каталог, поиск, вход/токен |
| **HentaiLib** | RU | Подсайт MangaLib (18+) |
| **SlashLib** | RU | Подсайт MangaLib |
| **ReadManga** | RU | Сеть ReadManga.club / GroupLe |
| **SeiManga** | RU | Подсайт ReadManga (18+) |
| **SelfManga** | RU | Подсайт ReadManga (авторская манга) |
| **MintManga** | RU | Подсайт ReadManga (18+) |
| **ReManga** | RU | Вход по паролю / WebView / токен |
| **MangaDex** | RU / EN | Официальный API v5 |
| **WeebCentral** | EN | Английская манга |
| **MangaPill** | EN | Английская манга |

### Ранобэ
| Сайт | Язык | Особенности |
|---|---|---|
| **RanobeLib** | RU | Сеть Lib (`api.cdnlibs.org`) |
| **LibreBook** | RU | Подсайт GroupLe / ReadManga |
| **SelfLib** | RU | Самиздат и ранобэ GroupLe |
| **FreeWebNovel** | EN | Английские веб-новеллы |
| **NovelBin** | EN | Английские ранобэ |

---

## Как загрузить репозиторий на GitHub и включить автообновления

### 1. Создайте репозиторий `KomaDrift` на GitHub
1. Откройте [github.com/new](https://github.com/new), введите название **`KomaDrift`** (публичный репозиторий).
2. Загрузите содержимое этой папки (через GitHub Desktop, VS Code, веб-интерфейс или `git`):

```bash
git init
git branch -M main
git add .
git commit -m "Initial commit: KomaDrift v1.2.0"
git remote add origin https://github.com/SoloMooRe/KomaDrift.git
git push -u origin main
```

### 2. Настройте подпись релизов (чтобы обновления ставились поверх старой версии)
Откройте в репозитории **Settings → Secrets and variables → Actions → New repository secret** и добавьте 4 секрета:
- `KEYSTORE_BASE64` — содержимое файла `signing-key-backup/KEYSTORE_BASE64.txt`
- `KEYSTORE_PASSWORD` — `mangaflow_keystore_2026`
- `KEY_ALIAS` — `mangaflow`
- `KEY_PASSWORD` — `mangaflow_keystore_2026`

### 3. Укажите репозиторий для обновлений
- В [gradle.properties](gradle.properties) уже прописан `KOMADRIFT_GITHUB_REPO=SoloMooRe/KomaDrift` (в GitHub Actions подставляется автоматически из `${{ github.repository }}`).
- В установленном приложении репозиторий уже привязан к `SoloMooRe/KomaDrift` (при желании его можно сменить в **Меню → Онлайн-обновления (GitHub) → Изменить**).

### 4. Выпуск нового обновления
- **Через сайт GitHub:** **Actions → Release APK → Run workflow** → введите тег (`v1.2.1`), `version_code` (`5`) и описание изменений.
- **Через Git-тег:**
  ```bash
  git tag v1.2.1
  git push origin v1.2.1
  ```
После завершения сборки релиз с `KomaDrift.apk` появится во вкладке **Releases**, и приложение на телефоне предложит скачать и установить обновление.
