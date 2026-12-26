package com.awqat.masjid;

import android.content.res.Resources;
import android.icu.text.NumberingSystem;
import android.os.LocaleList;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import com.awqat.masjid.AppSettings.NumberStyle;

final class DisplayFormat {
    // The updater and Android keep the original monotonically increasing version series.
    static String releaseLabel(String version) {
        if (version.matches("1\\.0\\.[0-9]{2,9}")) {
            int patch = Integer.parseInt(version.substring(4));
            if (patch >= 67 && patch <= 69) return digits(patch - 67);
        }
        return digits(version);
    }

    static final Locale ARABIC = Locale.forLanguageTag("ar");
    private static final String LATIN_DIGITS = "0123456789";
    private static final String ARABIC_DIGITS = "٠١٢٣٤٥٦٧٨٩";
    private static final String PERSIAN_DIGITS = "۰۱۲۳۴۵۶۷۸۹";
    private static final DigitSet LATIN = new DigitSet(null, "latn", LATIN_DIGITS);
    private static final DigitSet ARABIC_INDIC = new DigitSet(null, "arab", ARABIC_DIGITS);
    private static final DateTimeFormatter DATE =
        DateTimeFormatter.ofPattern("EEEE، d MMMM uuuu", ARABIC);
    private static final DateTimeFormatter DATE_ENGLISH =
        DateTimeFormatter.ofPattern("EEEE, d MMMM uuuu", Locale.ENGLISH);
    private static final DateTimeFormatter NUMERIC_DATE = DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    private static final DateTimeFormatter NUMERIC_MONTH = DateTimeFormatter.ofPattern("MM/uuuu", Locale.ROOT);
    private static final DateTimeFormatter NAMED_MONTH = DateTimeFormatter.ofPattern("MMMM uuuu", Locale.ROOT);
    private static volatile NumberStyle style = NumberStyle.SYSTEM;
    private static volatile DigitSet systemDigits = LATIN;

    private DisplayFormat() {}

    static void setup(NumberStyle savedStyle) {
        style = savedStyle;
    }

    static String digits(int value) {
        return digits(Integer.toString(value));
    }

    static String digits(String value) {
        return digits(value, style);
    }

    static String digits(String value, NumberStyle numberStyle) {
        int[] replacement = digitSet(numberStyle).values;
        StringBuilder result = new StringBuilder(value.length());
        for (int index = 0; index < value.length();) {
            int point = value.codePointAt(index);
            int digit = Character.digit(point, 10);
            result.appendCodePoint(digit < 0 ? point : replacement[digit]);
            index += Character.charCount(point);
        }
        return result.toString();
    }

    static String numericKeyCharacters() {
        return LATIN_DIGITS + ARABIC_DIGITS + PERSIAN_DIGITS + digitSet(style).characters;
    }

    static String asciiNumber(String value) {
        int[] localized = digitSet(style).values;
        StringBuilder result = new StringBuilder(value.length());
        String input = value.trim();
        for (int index = 0; index < input.length();) {
            int point = input.codePointAt(index);
            index += Character.charCount(point);
            int digit = Character.digit(point, 10);
            if (digit < 0) {
                for (int candidate = 0; candidate < localized.length; candidate++) {
                    if (localized[candidate] == point) {
                        digit = candidate;
                        break;
                    }
                }
            }
            if (digit >= 0) result.append((char) ('0' + digit));
            else if (point == '٫') result.append('.');
            else if (point == '−') result.append('-');
            else if (Character.getType(point) != Character.FORMAT) result.appendCodePoint(point);
        }
        return result.toString();
    }

    static String numberingSystemName(NumberStyle numberStyle) {
        return digitSet(numberStyle).name;
    }

    static Locale localizedNumberLocale(Locale language, NumberStyle numberStyle) {
        return new Locale.Builder().setLocale(language)
                .setUnicodeLocaleKeyword("nu", numberingSystemName(numberStyle)).build();
    }

    private static DigitSet digitSet(NumberStyle numberStyle) {
        if (numberStyle == NumberStyle.ARABIC) return ARABIC_INDIC;
        if (numberStyle == NumberStyle.ENGLISH) return LATIN;
        LocaleList locales = Resources.getSystem().getConfiguration().getLocales();
        Locale locale = locales.isEmpty() ? Locale.ROOT : locales.get(0);
        DigitSet cached = systemDigits;
        if (locale.equals(cached.locale)) return cached;
        NumberingSystem numbering = NumberingSystem.getInstance(locale);
        String characters = numbering.getDescription();
        boolean positional = !numbering.isAlgorithmic() && numbering.getRadix() == 10
                && characters.codePointCount(0, characters.length()) == 10;
        DigitSet resolved = new DigitSet(locale, positional ? numbering.getName() : LATIN.name,
                positional ? characters : LATIN_DIGITS);
        systemDigits = resolved;
        return resolved;
    }

    static String gregorianLabel(LocalDate date) {
        return gregorianLabel(date, false, style);
    }

    static String gregorianLabel(LocalDate date, AppSettings settings) {
        return gregorianLabel(date, settings.widgetGregorianMonthName, settings.numberStyle);
    }

    private static String gregorianLabel(LocalDate date, boolean monthName, NumberStyle numbers) {
        if (monthName) {
            String value = digits(date.format(L10n.english() ? DATE_ENGLISH : DATE), numbers);
            return gregorianDirection(value, L10n.english());
        }
        String weekday = date.getDayOfWeek().getDisplayName(java.time.format.TextStyle.FULL, L10n.locale());
        return weekday + (L10n.english() ? ", " : "، ") + numericLabel(date, NUMERIC_DATE, numbers);
    }

    static String gregorianMonth(LocalDate date, AppSettings settings) {
        if (settings.widgetGregorianMonthName) return digits(date.format(NAMED_MONTH.withLocale(L10n.locale())), settings.numberStyle);
        return numericLabel(date, NUMERIC_MONTH, settings.numberStyle);
    }

    private static String numericLabel(LocalDate date, DateTimeFormatter pattern, NumberStyle numbers) {
        String value = digits(date.format(pattern), numbers);
        return gregorianDirection(value, L10n.english());
    }

    // A slash between numbers otherwise joins all components into one left-to-right run.
    static String gregorianDirection(String value, boolean english) {
        return english ? value : "\u2067" + value.replace("/", "\u200f/\u200f") + "\u2069";
    }

    static String hijriLabel(HijriEngine.Date hijri) {
        return hijriLabel(hijri, style, L10n.english());
    }

    static String hijriLabel(HijriEngine.Date date, NumberStyle numbers, boolean english) {
        return hijriLabel(date, numbers, english, true, false);
    }

    static String hijriLabel(HijriEngine.Date date, NumberStyle numbers, boolean english,
                             boolean namedMonth, boolean includeMonthNumber) {
        String label;
        if (namedMonth) {
            String month = english ? L10n.tr(date.monthLabel) : date.monthLabel;
            if (includeMonthNumber) month += String.format(Locale.ROOT, " (%02d)", date.month);
            label = date.day + " " + month + " " + date.year;
        } else {
            String separator = english ? "/" : "\u200f/\u200f";
            label = date.day + separator + String.format(Locale.ROOT, "%02d", date.month) + separator + date.year;
        }
        // Keep the whole Arabic date, including the era, in one RTL isolate even inside an LTR host.
        String value = digits(label, numbers);
        return english ? value + " AH" : "\u2067" + value + " هـ\u2069";
    }

    private static final class DigitSet {
        final Locale locale;
        final String name;
        final String characters;
        final int[] values;

        DigitSet(Locale locale, String name, String characters) {
            this.locale = locale;
            this.name = name;
            this.characters = characters;
            values = characters.codePoints().toArray();
        }
    }
}
