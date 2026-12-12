package com.awqat.masjid;

import static com.awqat.masjid.L10n.tr;

import static com.awqat.masjid.DisplayFormat.digits;
import static com.awqat.masjid.Ui.*;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class AdhkarActivity extends LocalizedActivity {
    private static final class Entry {
        final String title, arabic, pronunciation, meaning, source, link;
        final int repeats;

        Entry(String title, String arabic, String pronunciation, String meaning, int repeats, String source, String link) {
            this.title = title;
            this.arabic = arabic;
            this.pronunciation = pronunciation;
            this.meaning = meaning;
            this.repeats = repeats;
            this.source = source;
            this.link = link;
        }
    }

    private static final Entry FORGIVENESS = new Entry("سيد الاستغفار",
        "اللَّهُمَّ أَنْتَ رَبِّي، لَا إِلَهَ إِلَّا أَنْتَ، خَلَقْتَنِي وَأَنَا عَبْدُكَ، وَأَنَا عَلَى عَهْدِكَ وَوَعْدِكَ مَا اسْتَطَعْتُ، أَعُوذُ بِكَ مِنْ شَرِّ مَا صَنَعْتُ، أَبُوءُ لَكَ بِنِعْمَتِكَ عَلَيَّ، وَأَبُوءُ بِذَنْبِي، فَاغْفِرْ لِي، فَإِنَّهُ لَا يَغْفِرُ الذُّنُوبَ إِلَّا أَنْتَ.",
        "Allāhumma anta rabbī, lā ilāha illā ant. Khalaqtanī wa-anā ‘abduk, wa-anā ‘alā ‘ahdika wa-wa‘dika mā istaṭa‘t. A‘ūdhu bika min sharri mā ṣana‘t. Abū’u laka bi-ni‘matika ‘alayya, wa-abū’u bi-dhanbī. Faghfir lī, fa-innahu lā yaghfiru adh-dhunūba illā ant.",
        "O Allah, You are my Lord. Only You are worthy of worship. You created me, and I am Your servant. I keep Your covenant and promise as best I can. I seek shelter in You from the wrong I have done. I acknowledge Your favor to me and confess my sin, so forgive me. You alone forgive sins.",
        1, "صحيح البخاري ٦٣٠٦", "bukhari:6306");

    private static final Entry PROTECTION = new Entry("الحفظ",
        "بِسْمِ اللَّهِ الَّذِي لَا يَضُرُّ مَعَ اسْمِهِ شَيْءٌ فِي الْأَرْضِ وَلَا فِي السَّمَاءِ، وَهُوَ السَّمِيعُ الْعَلِيمُ.",
        "Bismillāhi alladhī lā yaḍurru ma‘a ismihi shay’un fī al-arḍi wa-lā fī as-samā’, wa-huwa as-samī‘u al-‘alīm.",
        "In the name of Allah, with whose name nothing on earth or in heaven can cause harm. He hears and knows all.",
        3, "الترمذي ٣٣٨٨", "tirmidhi:3388");

    private static final Entry[][] GROUPS = {
        {new Entry("دعاء الصباح",
            "اللَّهُمَّ بِكَ أَصْبَحْنَا، وَبِكَ أَمْسَيْنَا، وَبِكَ نَحْيَا، وَبِكَ نَمُوتُ، وَإِلَيْكَ النُّشُورُ.",
            "Allāhumma bika aṣbaḥnā, wa-bika amsaynā, wa-bika naḥyā, wa-bika namūtu, wa-ilayka an-nushūr.",
            "O Allah, by You we enter the morning and the evening. By You we live and die, and to You we rise again.",
            1, "أبو داود ٥٠٦٨", "abudawud:5068"), FORGIVENESS, PROTECTION},
        {new Entry("دعاء المساء",
            "اللَّهُمَّ بِكَ أَمْسَيْنَا، وَبِكَ نَحْيَا، وَبِكَ نَمُوتُ، وَإِلَيْكَ النُّشُورُ.",
            "Allāhumma bika amsaynā, wa-bika naḥyā, wa-bika namūtu, wa-ilayka an-nushūr.",
            "O Allah, by You we enter the evening. By You we live and die, and to You we rise again.",
            1, "أبو داود ٥٠٦٨", "abudawud:5068"), FORGIVENESS, PROTECTION},
        {new Entry("الاستغفار", "أَسْتَغْفِرُ اللَّهَ.", "Astaghfirullāh.", "I ask Allah to forgive me.",
            3, "صحيح مسلم ٥٩١", "muslim:591"),
         new Entry("الدعاء بعد السلام", "اللَّهُمَّ أَنْتَ السَّلَامُ، وَمِنْكَ السَّلَامُ، تَبَارَكْتَ ذَا الْجَلَالِ وَالْإِكْرَامِ.",
            "Allāhumma anta as-salāmu wa-minka as-salāmu, tabārakta dhā al-jalāli wa-al-ikrām.",
            "O Allah, You are Peace and peace comes from You. Blessed are You, Possessor of majesty and honor.",
            1, "صحيح مسلم ٥٩١", "muslim:591"),
         new Entry("خاتمة التسبيح", "لَا إِلَهَ إِلَّا اللَّهُ وَحْدَهُ لَا شَرِيكَ لَهُ، لَهُ الْمُلْكُ وَلَهُ الْحَمْدُ، وَهُوَ عَلَى كُلِّ شَيْءٍ قَدِيرٌ.",
            "Lā ilāha illā Allāhu waḥdahu lā sharīka lah. Lahu al-mulku wa-lahu al-ḥamdu, wa-huwa ‘alā kulli shay’in qadīr.",
            "Allah alone is worthy of worship and has no partner. His is all sovereignty and all praise, and He has power over everything.",
            1, "صحيح مسلم ٥٩٧", "muslim:597")},
        {new Entry("عند وضع الرأس للنوم", "اللَّهُمَّ بِاسْمِكَ أَمُوتُ وَأَحْيَا.",
            "Allāhumma bismika amūtu wa-aḥyā.", "O Allah, in Your name I die and live.",
            1, "صحيح البخاري ٦٣٢٥", "bukhari:6325"),
         new Entry("دعاء الوقاية", "اللَّهُمَّ قِنِي عَذَابَكَ يَوْمَ تَبْعَثُ عِبَادَكَ.",
            "Allāhumma qinī ‘adhābaka yawma tab‘athu ‘ibādak.",
            "O Allah, protect me from Your punishment on the day You raise Your servants.",
            1, "أبو داود ٥٠٤٥", "abudawud:5045"),
         new Entry("التسبيح قبل النوم", "سُبْحَانَ اللَّهِ ٣٣ مرة، وَالْحَمْدُ لِلَّهِ ٣٣ مرة، وَاللَّهُ أَكْبَرُ ٣٤ مرة.",
            "Subḥānallāh thirty-three times, al-ḥamdu lillāh thirty-three times, and Allāhu akbar thirty-four times.",
            "Glory be to Allah, all praise belongs to Allah, and Allah is greater than all.",
            0, "صحيح البخاري ٥٣٦١", "bukhari:5361")}
    };

    private static final String[] TITLES = {"الصباح", "المساء", "بعد الصلاة", "قبل النوم"};
    private Ui ui;
    private SharedPreferences storage;
    private boolean dark;
    private boolean meanings;
    private int font;
    private int group;

    @Override protected void onCreate(Bundle state) {
        dark = applyAppearance(new AppSettings(this));
        super.onCreate(state);
        storage = getSharedPreferences("adhkar_reader", MODE_PRIVATE);
        group = state == null ? storage.getInt("group", 0) : state.getInt("group", 0);
        meanings = storage.getBoolean("meanings", L10n.english());
        font = Math.max(17, Math.min(34, storage.getInt("font", 22)));
        ui = new Ui(this);
        render();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("group", group);
        super.onSaveInstanceState(state);
    }

    private void render() {
        Ui.applyColors(this, dark);
        LinearLayout root = ui.column();
        root.setBackgroundColor(BG);
        Ui.insetPage(getWindow(), root, dark);
        LinearLayout title = ui.row();
        ui.pad(title, 18, 10, 10);
        ui.weighted(title, ui.text(tr("الأذكار اليومية"), 25, INK, true));
        title.addView(ui.button(tr("عودة"), false, this::finish));
        root.addView(title);
        ScrollView scroll = new ScrollView(this);
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout page = ui.column();
        ui.pad(page, 17, 4, 19);
        scroll.addView(page);
        controls(page);
        for (Entry item : GROUPS[group]) {
            ui.gap(page, 9);
            LinearLayout card = ui.card(page);
            ui.pad(card, 14, 10, 10);
            card.addView(ui.text(tr(item.title), 14, ACCENT, true));
            ui.gap(card, 4);
            TextView arabic = ui.text(item.arabic, font, INK, false);
            arabic.setTextDirection(View.TEXT_DIRECTION_RTL);
            arabic.setLineSpacing(ui.dp(5), 1);
            card.addView(arabic);
            if (item.repeats > 0) card.addView(ui.text(tr("التكرار  ") + digits(item.repeats), 13, ACCENT, true));
            if (meanings) {
                ui.gap(card, 7);
                card.addView(latin(item.pronunciation, INK));
                ui.gap(card, 5);
                card.addView(latin(item.meaning, SUB));
            }
            ui.gap(card, 6);
            card.addView(ui.button(tr(item.source), false, () -> openSource(item.link)));
        }
        setContentView(root);
        root.requestApplyInsets();
    }

    private void controls(LinearLayout page) {
        for (int pair = 0; pair < 2; pair++) {
            LinearLayout row = ui.row();
            for (int i = pair * 2; i < pair * 2 + 2; i++) {
                int index = i;
                ui.weighted(row, ui.button(tr(TITLES[i]), group == i, () -> {
                    group = index;
                    storage.edit().putInt("group", group).apply();
                    render();
                }));
            }
            page.addView(row);
            ui.gap(page, 4);
        }
        LinearLayout tools = ui.row();
        LinearLayout fontButtons = ui.row();
        fontButtons.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        TextView smaller = ui.stepFace(tr("أ−"));
        smaller.setOnClickListener(view -> setFont(-2));
        smaller.setContentDescription(tr("تصغير خط الأذكار"));
        fontButtons.addView(smaller, ui.stepSize());
        TextView larger = ui.stepFace(tr("أ+"));
        larger.setOnClickListener(view -> setFont(2));
        larger.setContentDescription(tr("تكبير خط الأذكار"));
        fontButtons.addView(larger, ui.stepSize());
        tools.addView(fontButtons);
        ui.weighted(tools, ui.button(meanings ? tr("إخفاء النطق والمعنى") : tr("النطق والمعنى بالإنجليزية"), false, () -> {
            meanings = !meanings;
            storage.edit().putBoolean("meanings", meanings).apply();
            render();
        }));
        page.addView(tools);
    }

    private void setFont(int step) {
        font = Math.max(17, Math.min(34, font + step));
        storage.edit().putInt("font", font).apply();
        render();
    }

    private TextView latin(String value, int color) {
        TextView text = ui.text(value, 14, color, false);
        text.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        text.setTextDirection(View.TEXT_DIRECTION_LTR);
        return text;
    }

    private void openSource(String path) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://sunnah.com/" + path)));
        } catch (ActivityNotFoundException ignored) {
            // The reference remains readable offline on the card.
        }
    }
}
