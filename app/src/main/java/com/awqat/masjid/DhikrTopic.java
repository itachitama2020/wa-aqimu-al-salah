package com.awqat.masjid;

import com.awqat.masjid.DhikrCatalog.Category;
import com.awqat.masjid.DhikrCatalog.Entry;

/** Reading subjects are independent of legacy categories and stable Hisn chapter IDs. */
enum DhikrTopic {
    MORNING(R.string.topic_morning, Category.MORNING),
    EVENING(R.string.topic_evening, Category.EVENING),
    SLEEP(R.string.topic_sleep, Category.BEDTIME),
    WAKE(R.string.topic_wake, Category.BEDTIME),
    ADHAN(R.string.topic_adhan, Category.AFTER_ADHAN),
    WUDU(R.string.topic_wudu, Category.BEFORE_PRAYER),
    BEFORE(R.string.topic_before, Category.BEFORE_PRAYER),
    DURING(R.string.topic_during, Category.IN_PRAYER),
    AFTER(R.string.topic_after, Category.AFTER_PRAYER),
    TASBIH(R.string.topic_tasbih, Category.AFTER_PRAYER),
    WITR(R.string.topic_witr, Category.IN_PRAYER),
    ISTIKHARA(R.string.topic_istikhara, Category.AFTER_PRAYER),
    HOUSE(R.string.topic_house, Category.GENERAL),
    MOSQUE(R.string.topic_mosque, Category.GENERAL),
    TOILET(R.string.topic_toilet, Category.GENERAL),
    MARKET(R.string.topic_market, Category.GENERAL),
    CLOTHING(R.string.topic_clothing, Category.GENERAL),
    FOOD(R.string.topic_food, Category.GENERAL),
    FAST(R.string.topic_fast, Category.GENERAL),
    GATHERING(R.string.topic_gathering, Category.GENERAL),
    PRAISE(R.string.topic_praise, Category.GENERAL),
    SUPPLICATION(R.string.topic_supplication, Category.GENERAL),
    DISTRESS(R.string.topic_distress, Category.GENERAL),
    PROTECTION(R.string.topic_protection, Category.GENERAL),
    FAMILY(R.string.topic_family, Category.OCCASIONS),
    ILLNESS(R.string.topic_illness, Category.OCCASIONS),
    FUNERAL(R.string.topic_funeral, Category.OCCASIONS),
    WEATHER(R.string.topic_weather, Category.OCCASIONS),
    TRAVEL(R.string.topic_travel, Category.TRAVEL),
    HAJJ(R.string.topic_hajj, Category.TRAVEL),
    MANNERS(R.string.topic_manners, Category.GENERAL);

    final int label;
    final Category category;

    DhikrTopic(int label, Category category) {
        this.label = label;
        this.category = category;
    }

    static DhikrTopic forEntry(Entry entry, Category category) {
        String id = entry.id();
        if (id.startsWith("hisn-")) return chapter(Integer.parseInt(id.split("-")[1]));
        return switch (id) {
            case "mosque-enter", "mosque-leave", "mosque-protection" -> MOSQUE;
            case "wudu-testimony", "wudu-repentance" -> WUDU;
            case "wake" -> WAKE;
            case "leave-home" -> HOUSE;
            case "prayer-witr" -> WITR;
            case "prayer-takbir-alternative", "prayer-ten", "prayer-twenty-five" -> TASBIH;
            case "shelter-on-arrival", "dua-travel" -> TRAVEL;
            case "parents", "reconciliation", "dua-prayer-and-family" -> FAMILY;
            case "hardship", "jonah" -> DISTRESS;
            case "before-meal", "after-meal" -> FOOD;
            case "four-phrases", "light-on-tongue", "treasure", "daily-repentance" -> PRAISE;
            default -> switch (category) {
                case BEFORE_PRAYER -> BEFORE;
                case AFTER_PRAYER -> AFTER;
                case IN_PRAYER -> DURING;
                case AFTER_ADHAN -> ADHAN;
                case GENERAL -> SUPPLICATION;
                case BEDTIME -> SLEEP;
                case MORNING -> MORNING;
                case EVENING -> EVENING;
                case TRAVEL -> TRAVEL;
                case OCCASIONS -> MANNERS;
            };
        };
    }

    private static DhikrTopic chapter(int number) {
        return switch (number) {
            case 1 -> WAKE;
            case 2, 3, 4, 5 -> CLOTHING;
            case 6, 7 -> TOILET;
            case 8, 9 -> WUDU;
            case 10, 11 -> HOUSE;
            case 12 -> BEFORE;
            case 13, 14 -> MOSQUE;
            case 15 -> ADHAN;
            case 16, 17, 18, 19, 20, 21, 22, 23, 24, 43 -> DURING;
            case 25 -> AFTER;
            case 26 -> ISTIKHARA;
            case 27 -> MORNING;
            case 28 -> EVENING;
            case 29, 30, 31, 32 -> SLEEP;
            case 33, 34 -> WITR;
            case 35, 36, 42, 44, 47, 83 -> DISTRESS;
            case 37, 38, 39, 40, 41, 46, 89, 93, 95, 127, 129 -> PROTECTION;
            case 45, 108, 130, 131, 132 -> PRAISE;
            case 48, 49, 80, 81, 82 -> FAMILY;
            case 50, 51, 52, 125, 126 -> ILLNESS;
            case 53, 54, 55, 56, 57, 58, 59, 60, 61 -> FUNERAL;
            case 62, 63, 64, 65, 66, 67, 68 -> WEATHER;
            case 69, 74, 75, 76 -> FAST;
            case 70, 71, 72, 73, 77 -> FOOD;
            case 78, 79, 85, 86, 87, 88, 90, 94, 109, 110, 113, 114, 115 -> GATHERING;
            case 96, 97, 98, 100, 101, 102, 103, 104, 105, 106 -> TRAVEL;
            case 99 -> MARKET;
            case 116, 117, 118, 119, 120, 121, 122 -> HAJJ;
            default -> MANNERS;
        };
    }
}
