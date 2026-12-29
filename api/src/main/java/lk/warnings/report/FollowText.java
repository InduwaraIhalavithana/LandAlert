package lk.warnings.report;

import lk.warnings.report.FollowRepository.Change;
import lk.warnings.report.FollowRepository.News;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * The emails of "Notify me", in the language of the page on which it was pressed. The words are those of the website (web/src/app/i18n).
 * They name the type and the area, which everyone can read on the site anyway, but no spot, no person and no comment.
 */
enum FollowText {
    EN("{type} in {area}: {state}",
        Map.of(Report.Type.FLOOD, "Flood", Report.Type.LANDSLIDE, "Landslide", Report.Type.ROAD, "Blocked road", Report.Type.ACCIDENT, "Vehicle accident",
            Report.Type.TREE, "Fallen tree or power line", Report.Type.BUILDING, "Building damage", Report.Type.POWER, "Power cut"),
        "confirmed", "disputed", "cleared", "road is clear", "power is back", "hidden",
        "Other people confirmed this warning.",
        "More people said “Not true” than confirmed it. Be careful all the same.",
        "It was marked as over. This does not mean there is no danger.",
        "The admin hid this warning, so it is no longer on the site. This does not mean there is no danger. No more emails come about it.",
        "This is a sample, made up to show how the site works. This did not happen.", """
        {what}
        As of {time}, Sri Lanka time

        {meaning}

        This is a community warning, not official. In danger, call 117.
        """, """

        See the warning: {link}

        You get this email because you pressed “Notify me”. To stop, open the warning and press the button again.
        """),
    SI("{type}, {area}: {state}",
        Map.of(Report.Type.FLOOD, "ගංවතුර", Report.Type.LANDSLIDE, "නායයෑම", Report.Type.ROAD, "අවහිර වූ මාර්ගය", Report.Type.ACCIDENT, "රිය අනතුර",
            Report.Type.TREE, "කඩා වැටුණු ගසක් හෝ විදුලි රැහැනක්", Report.Type.BUILDING, "ගොඩනැගිලි හානි", Report.Type.POWER, "විදුලිය විසන්ධි වීම"),
        "තහවුරු කර ඇත", "මතභේද ඇත", "අවසන් වී ඇත", "මාර්ගය විවෘතයි", "විදුලිය නැවත ලැබී ඇත", "සඟවා ඇත",
        "තවත් අය මෙම අනතුරු ඇඟවීම තහවුරු කර ඇත.",
        "තහවුරු කළ අයට වඩා වැඩි දෙනෙක් “සත්‍ය නොවේ” යැයි කීහ. කෙසේ වෙතත් ප්‍රවේශම් වන්න.",
        "මෙය අවසන් ලෙස සලකුණු කර ඇත. මෙයින් අනතුරක් නැති බව අදහස් නොවේ.",
        "පරිපාලක මෙම අනතුරු ඇඟවීම සඟවා ඇති නිසා එය තවදුරටත් වෙබ් අඩවියේ නැත. මෙයින් අනතුරක් නැති බව අදහස් නොවේ. මේ ගැන තවත් විද්‍යුත් තැපෑල් නොඑයි.",
        "මෙය නියැදියකි. වෙබ් අඩවිය ක්‍රියා කරන ආකාරය පෙන්වීමට සාදන ලද්දකි. මෙය සැබවින්ම සිදු වූවක් නොවේ.", """
        {what}
        {time} වන විට, ශ්‍රී ලංකා වේලාව

        {meaning}

        මෙය ප්‍රජා අනතුරු ඇඟවීමකි, නිල එකක් නොවේ. අනතුරකදී 117 අමතන්න.
        """, """

        අනතුරු ඇඟවීම බලන්න: {link}

        ඔබ “මට දන්වන්න” එබූ නිසා මෙම විද්‍යුත් තැපෑල ලැබේ. නැවැත්වීමට අනතුරු ඇඟවීම විවෘත කර බොත්තම නැවත ඔබන්න.
        """),
    TA("{type}, {area}: {state}",
        Map.of(Report.Type.FLOOD, "வெள்ளம்", Report.Type.LANDSLIDE, "மண்சரிவு", Report.Type.ROAD, "தடைப்பட்ட வீதி", Report.Type.ACCIDENT, "வாகன விபத்து",
            Report.Type.TREE, "விழுந்த மரம் அல்லது மின்கம்பி", Report.Type.BUILDING, "கட்டடச் சேதம்", Report.Type.POWER, "மின்வெட்டு"),
        "உறுதிப்படுத்தப்பட்டது", "கருத்து வேறுபாடு உள்ளது", "முடிந்துவிட்டது", "வீதி திறந்துள்ளது", "மின்சாரம் திரும்பியது", "மறைக்கப்பட்டது",
        "வேறு சிலர் இந்த எச்சரிக்கையை உறுதிப்படுத்தினர்.",
        "உறுதிப்படுத்தியவர்களை விட அதிகமானோர் “உண்மையல்ல” என்றனர். இருந்தாலும் கவனமாக இருங்கள்.",
        "இது முடிந்ததாகக் குறிக்கப்பட்டுள்ளது. ஆபத்து இல்லை என்று இதற்கு அர்த்தமல்ல.",
        "நிர்வாகி இந்த எச்சரிக்கையை மறைத்துள்ளார், எனவே இது இனி தளத்தில் இல்லை. ஆபத்து இல்லை என்று இதற்கு அர்த்தமல்ல. இது பற்றி இனி மின்னஞ்சல் வராது.",
        "இது ஒரு மாதிரி. தளம் செயல்படும் விதத்தைக் காட்ட உருவாக்கப்பட்டது. இது உண்மையில் நடக்கவில்லை.", """
        {what}
        {time} நிலவரப்படி, இலங்கை நேரம்

        {meaning}

        இது சமூக எச்சரிக்கை, அதிகாரபூர்வமானது அல்ல. ஆபத்தில் 117ஐ அழையுங்கள்.
        """, """

        எச்சரிக்கையைப் பாருங்கள்: {link}

        நீங்கள் “எனக்குத் தெரிவியுங்கள்” என்பதை அழுத்தியதால் இந்த மின்னஞ்சல் வருகிறது. நிறுத்த, எச்சரிக்கையைத் திறந்து பொத்தானை மீண்டும் அழுத்துங்கள்.
        """);

    /** Without words, so it is right in every language. */
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT).withZone(ZoneId.of("Asia/Colombo"));

    private final Map<Report.Type, String> types;
    private final String what, confirmed, disputed, over, roadClear, powerBack, hidden, confirmedText, disputedText, overText, hiddenText, sample, start, end;

    FollowText(String what, Map<Report.Type, String> types, String confirmed, String disputed, String over, String roadClear, String powerBack, String hidden,
               String confirmedText, String disputedText, String overText, String hiddenText, String sample, String start, String end) {
        this.what = what;
        this.types = types;
        this.confirmed = confirmed;
        this.disputed = disputed;
        this.over = over;
        this.roadClear = roadClear;
        this.powerBack = powerBack;
        this.hidden = hidden;
        this.confirmedText = confirmedText;
        this.disputedText = disputedText;
        this.overText = overText;
        this.hiddenText = hiddenText;
        this.sample = sample;
        this.start = start;
        this.end = end;
    }

    static FollowText in(String language) {
        return valueOf(language.toUpperCase(Locale.ROOT));
    }

    String subject(News n) {
        return what.replace("{type}", types.get(n.type())).replace("{area}", n.areas()).replace("{state}", state(n));
    }

    /** {@code link}: left out for a hidden warning, whose page is gone. */
    String body(News n, Instant now, String link) {
        String meaning = switch (n.change()) {
            case CONFIRMED -> confirmedText;
            case DISPUTED -> disputedText;
            case CLEARED -> overText;
            case HIDDEN -> hiddenText;
        };
        String text = start.replace("{what}", subject(n)).replace("{time}", TIME.format(now)).replace("{meaning}", n.sample() ? meaning + "\n\n" + sample : meaning);
        return n.change() == Change.HIDDEN ? text : text + end.replace("{link}", link);
    }

    private String state(News n) {
        return switch (n.change()) {
            case CONFIRMED -> confirmed;
            case DISPUTED -> disputed;
            case CLEARED -> switch (n.type()) {
                case POWER -> powerBack;
                case ROAD, ACCIDENT -> roadClear;
                default -> over;
            };
            case HIDDEN -> hidden;
        };
    }
}
