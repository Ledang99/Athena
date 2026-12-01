# Athena

Athena is a private, local catalog for large PDF and EPUB collections. It
scans ebook folders in place, lets you search by title or author, and reports
exact or possible duplicate files.

This first release is intentionally read-only: Athena does not rename, move,
delete, or upload ebooks.

## Windows features

- Scan multiple ebook folders and their subfolders
- Read PDF and EPUB title, author, and ISBN metadata
- Re-scan incrementally without reprocessing unchanged files
- Search by title or author and filter by file format
- Detect exact copies with SHA-256 file fingerprints
- Flag possible alternate files or editions by normalized title and author
- Keep all catalog data in a local SQLite database

## Run on Windows 11

Install these prerequisites:

- [Python 3.12 or newer](https://www.python.org/downloads/)
- [Node.js 22 or newer](https://nodejs.org/)
- [uv](https://docs.astral.sh/uv/getting-started/installation/)

Open PowerShell in the project folder and run:

```powershell
uv sync
npm install
npm run dev
```

Open [http://127.0.0.1:43181](http://127.0.0.1:43181). The development command
starts both the local API and web interface.

For a production-style local run:

```powershell
npm run build
npm start
```

Then open [http://127.0.0.1:43182](http://127.0.0.1:43182).

## Local data and privacy

The SQLite catalog is stored at:

```text
%USERPROFILE%\.project-athena\athena.db
```

Set `ATHENA_DATA_DIR` before starting Athena to use another location. Ebook
files stay in their original folders. The server binds to `127.0.0.1` by
default, so it is available only on the laptop.

## Duplicate reports

- **Exact copies** have identical file contents, regardless of filename.
- **Possible matches** have matching title and author metadata but different
  file contents. They may be alternate formats or editions and require review.

No file operation is performed from either report.

## Android app

The native app in [`android/`](android/) is the phone-first reading inbox:

Download the current test build:
[`athena-v0.15.0-debug.zip`](releases/athena-v0.15.0-debug.zip)

- **Back returns to the library**: the phone back button closes the open book and stays in Athena. It leaves the app only from the library. The book screen uses a back icon, and Settings shows the installed version.
- **Book and chapter summaries**: open a book, or choose **Summary** from its menu, then tap **Summarize this book**. The overview and the first chapters appear together at the top of that page, quoted from the file. Nothing is fetched from the internet. Summaries are included in Backup & Restore.
- **Backup & Restore**: export a complete `.zip` archive containing all notes, text summaries, mind-map image attachments, custom categories, reading statuses, and folder links to save or restore after reinstalling
- **E-Ink / High-Contrast Mode**: pure black-and-white mode with zero dithering and crisp borders for e-paper readers (Boox, Meebook)
- **Renamed to Athena**: clean, refined identity across launcher and reading shelf
- **Table of Contents & Text Extraction (Phase B)**: extract embedded bookmarks, chapter outlines, and chapter texts from PDF and EPUB ebooks directly inside the Dossier, with one-tap excerpt saving to notes
- **Book Dossier**: tap any book to open its dedicated study page
- **Edit details**: full metadata, tag, status, and category editing right from the Dossier and Shelf
- **Status dropdown**: easily select Unread / Reading / Finished from a dropdown
- **Custom categories**: add, edit, or delete categories manually in both Settings and Edit dialogs
- **Visual summaries & mind maps**: attach Pinterest/web infographics and slides with full pinch-to-zoom
- **Per-book notes**: write takeaways or review notes directly attached to a specific ebook
- Moon+-style reading shelf with a compact top bar and cover tiles by default
- Switch between **Tiles** and **Details** views
- Multi-folder libraries (add, remove, rescan all)
- Section menu: All Books, Unread / Reading / Finished, folders, collections
- Search, filter, and sort from the top liner
- Capture category tags from ebook metadata, with manual edits that survive rescan
- Organize books and notes into standard collections (Habits, Investing, and more)
- Track reading status and sort by recently opened
- Detect exact copies and likely matches with folder locations
- Choose a preferred ebook viewer from Settings
- Open ebooks in Moon+ Reader or your preferred viewer
- Save selected Moon+ passages through **Share → Athena**

The catalog and captured passages stay in the app's private SQLite database.
Folder access is read-only, and Athena never deletes or moves an ebook.

### Build and install

Open `android/` in Android Studio, or use JDK 17 or newer and an Android SDK:

```bash
cd android
./gradlew assembleDebug
```

Install the generated APK on a USB-connected phone:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Development checks

```powershell
uv run pytest
npm run lint
npm run build
```

```bash
cd android
./gradlew testDebugUnitTest lintDebug assembleDebug
```

## Planned later

Laptop pairing, Wi-Fi transfer, topic search, and model-written
summaries are intentionally outside this Android test build. The
overview and chapter summaries already in the app are quoted from the
ebook file on the phone.
