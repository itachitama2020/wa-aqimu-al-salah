package com.awqat.masjid;

import com.awqat.masjid.DhikrCatalog.Entry;

/** Stable source groups, independent of the occasion a verse or prayer is read on. */
enum DhikrOrigin {
    PROPHETIC(R.string.dhikr_prophetic), QURAN(R.string.dhikr_quran),
    PROPHETIC_DUA(R.string.dhikr_prophetic_dua), QURAN_DUA(R.string.dhikr_quran_dua),
    COMPANIONS(R.string.dhikr_companions), OTHER(R.string.dhikr_other);

    final int label;
    DhikrOrigin(int label) { this.label = label; }

    static DhikrOrigin of(DhikrLibrary library, Entry entry) {
        if (library.isPersonal(entry)) {
            int index = library.edits.origin(entry);
            return index >= 0 && index < values().length ? values()[index] : OTHER;
        }
        return catalog(entry.id());
    }

    // Entries containing instructions or unattributed material are kept separate.
    static DhikrOrigin catalog(String id) {
        return switch (id) {
            case "hisn-57-1", "hisn-63-1", "hisn-69-2", "hisn-109-2" -> COMPANIONS;
            case "world-and-next", "increase-knowledge", "parents", "reconciliation",
                    "forgive-believers", "dua-prayer-and-family", "dua-firm-hearts", "dua-pardon",
                    "dua-need", "dua-travel", "jonah", "hisn-118-1", "hisn-36-3" -> QURAN_DUA;
            case "prayer-kursi", "prayer-ikhlas", "prayer-falaq", "prayer-nas", "daily-ikhlas",
                    "daily-falaq", "daily-nas", "bedtime-ikhlas", "bedtime-falaq", "bedtime-nas",
                    "hisn-1-4", "hisn-25-5", "hisn-25-6", "hisn-27-2", "hisn-27-3", "hisn-28-2",
                    "hisn-28-3", "hisn-29-1", "hisn-29-2", "hisn-29-3", "hisn-29-14", "hisn-37-3",
                    "hisn-27-10", "hisn-28-10" -> QURAN;
            case "prayer-peace", "prayer-help", "wudu-repentance", "walk-to-prayer", "mosque-enter",
                    "mosque-protection", "mosque-leave", "adhan-blessing", "adhan-wasilah", "morning-start",
                    "evening-start", "forgiveness", "well-being", "against-evil", "evening-refuge",
                    "bedtime-protection", "guidance", "religion", "day-kingdom", "night-kingdom",
                    "fajr-benefit", "bedtime-trust", "heart", "daily-repentance", "shelter-on-arrival",
                    "hisn-9-2", "hisn-9-3", "hisn-10-1", "hisn-15-4", "hisn-16-1", "hisn-16-3",
                    "hisn-16-4", "hisn-17-2", "hisn-19-2", "hisn-19-6", "hisn-19-7", "hisn-21-2",
                    "hisn-25-8", "hisn-29-4", "hisn-29-5", "hisn-29-6", "hisn-29-11", "hisn-29-13",
                    "hisn-29-15", "hisn-36-2", "hisn-52-1", "hisn-102-2" -> PROPHETIC_DUA;
            case "between-calls", "hisn-15-5", "hisn-48-1", "hisn-57-2", "hisn-57-3", "hisn-58-2",
                    "hisn-115-1", "hisn-41-4" -> OTHER;
            default -> id.startsWith("hisn-") ? hisn(id) : PROPHETIC;
        };
    }

    private static DhikrOrigin hisn(String id) {
        int split = id.lastIndexOf('-');
        int chapter = Integer.parseInt(id.substring(5, split));
        if (chapter == 27 || chapter == 28) {
            int row = Integer.parseInt(id.substring(split + 1));
            return row >= 4 && row <= 17 && row != 13 && row != 14 && row != 17
                    || row >= 22 || chapter == 28 && row == 21 ? PROPHETIC_DUA : PROPHETIC;
        }
        return switch (chapter) {
            case 3,4,6,7,12,13,14,20,23,24,26,31,33,35,37,38,39,40,42,43,44,49,50,54,55,56,61,
                    62,64,65,67,68,72,73,74,77,78,79,80,81,82,83,85,86,87,88,90,91,92,93,94,95,
                    97,98,104,105,113,125,128,129 -> PROPHETIC_DUA;
            case 32,41,45,46,51,60,75,89,108,109,111,112,114,117,119,121,122,124,126,132,133 -> OTHER;
            default -> PROPHETIC;
        };
    }
}
