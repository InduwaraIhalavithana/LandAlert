package lk.warnings.alert;

import lk.warnings.alert.AlertRepository.Kind;

import java.util.Map;

/** The words of an alert, in the language chosen for the device. The names of the types are those of the website; a test compares them. */
final class AlertText {
    record Text(String title, String body) {}

    /** {@code near} and {@code inArea} take the name of the place. {@code confirmed} and {@code approved} say why the alert comes. */
    private record Words(String start, Map<String, String> types, String near, String inArea, String confirmed, String approved,
                         String over, String powerBack, String roadClear, String cleared, String correction, String hidden, String notSafe) {}

    private static final Map<String, Words> ALL = Map.of(
        "en", new Words("COMMUNITY: ", Map.of("FLOOD", "Flood", "LANDSLIDE", "Landslide", "ROAD", "Blocked road", "ACCIDENT", "Vehicle accident",
            "TREE", "Fallen tree or power line", "BUILDING", "Building damage", "POWER", "Power cut"),
            "Near “{place}”.", "In the area of “{place}”.", "People nearby confirmed it. This is not an official warning. Open it to see what to do.",
            "Checked by the site admin. People nearby have not confirmed it yet. This is not an official warning. Open it to see what to do.",
            "{type}, cleared", "Power is back", "Road is clear", "It was marked as over.",
            "Correction, {type}", "The site admin removed this warning, because it was fake or a mistake.", "This does not mean there is no danger."),
        "si", new Words("ප්‍රජා අනතුරු ඇඟවීම: ", Map.of("FLOOD", "ගංවතුර", "LANDSLIDE", "නායයෑම", "ROAD", "අවහිර වූ මාර්ගය", "ACCIDENT", "රිය අනතුර",
            "TREE", "කඩා වැටුණු ගසක් හෝ විදුලි රැහැනක්", "BUILDING", "ගොඩනැගිලි හානි", "POWER", "විදුලිය විසන්ධි වීම"),
            "“{place}” අසල.", "“{place}” ප්‍රදේශයේ.", "අසල සිටින අය එය තහවුරු කර ඇත. මෙය නිල අනතුරු ඇඟවීමක් නොවේ. කළ යුතු දේ බැලීමට විවෘත කරන්න.",
            "වෙබ් අඩවියේ පරිපාලක පරීක්ෂා කර ඇත. අසල සිටින අය තවම එය තහවුරු කර නැත. මෙය නිල අනතුරු ඇඟවීමක් නොවේ. කළ යුතු දේ බැලීමට විවෘත කරන්න.",
            "{type}, අවසන් වී ඇත", "විදුලිය නැවත ලැබී ඇත", "මාර්ගය විවෘතයි", "මෙය අවසන් ලෙස සලකුණු කර ඇත.",
            "නිවැරදි කිරීමක්, {type}", "මෙම අනතුරු ඇඟවීම ව්‍යාජ හෝ වැරදීමක් නිසා වෙබ් අඩවියේ පරිපාලක එය ඉවත් කළේය.", "මෙයින් අනතුරක් නැති බව අදහස් නොවේ."),
        "ta", new Words("சமூக எச்சரிக்கை: ", Map.of("FLOOD", "வெள்ளம்", "LANDSLIDE", "மண்சரிவு", "ROAD", "தடைப்பட்ட வீதி", "ACCIDENT", "வாகன விபத்து",
            "TREE", "விழுந்த மரம் அல்லது மின்கம்பி", "BUILDING", "கட்டடச் சேதம்", "POWER", "மின்வெட்டு"),
            "“{place}” அருகில்.", "“{place}” பிரதேசத்தில்.", "அருகிலுள்ளவர்கள் இதை உறுதிப்படுத்தினர். இது அதிகாரபூர்வ எச்சரிக்கை அல்ல. செய்ய வேண்டியவற்றைப் பார்க்கத் திறவுங்கள்.",
            "தள நிர்வாகி சரிபார்த்தார். அருகிலுள்ளவர்கள் இதை இன்னும் உறுதிப்படுத்தவில்லை. இது அதிகாரபூர்வ எச்சரிக்கை அல்ல. செய்ய வேண்டியவற்றைப் பார்க்கத் திறவுங்கள்.",
            "{type}, முடிந்துவிட்டது", "மின்சாரம் திரும்பியது", "வீதி திறந்துள்ளது", "இது முடிந்ததாகக் குறிக்கப்பட்டுள்ளது.",
            "திருத்தம், {type}", "இந்த எச்சரிக்கை போலியானது அல்லது தவறானது என்பதால் தள நிர்வாகி அதை நீக்கினார்.", "ஆபத்து இல்லை என்று இதற்கு அர்த்தமல்ல."));

    private AlertText() {}

    /** {@code place} is empty when the person has deleted it since. */
    static Text of(Kind kind, String type, String place, boolean wholeArea, boolean approved, String language) {
        Words w = ALL.get(language);
        String name = w.types().get(type);
        String where = place == null ? "" : (wholeArea ? w.inArea() : w.near()).replace("{place}", place) + " ";
        return switch (kind) {
            case WARNING -> new Text(w.start() + name, where + (approved ? w.approved() : w.confirmed()));
            case CLEARED -> new Text(w.start() + switch (type) {
                case "POWER" -> w.powerBack();
                case "ROAD", "ACCIDENT" -> w.roadClear();
                default -> w.over().replace("{type}", name);
            }, where + w.cleared() + " " + w.notSafe());
            case HIDDEN -> new Text(w.start() + w.correction().replace("{type}", name), where + w.hidden() + " " + w.notSafe());
        };
    }

}
