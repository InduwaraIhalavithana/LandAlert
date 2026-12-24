package lk.warnings.account;

import java.util.Map;

/** The mails about an account, in the language the person was using. {code} and {minutes} are filled in. */
enum MailText {
    SIGN_UP(Map.of(
        "en", new Text("Your LandAlert sign-up code", """
            Your code is {code}

            Type it on the LandAlert page to finish signing up. It works for {minutes} minutes.

            If you did not ask for this, ignore this email. No account is made without the code.
            """),
        "si", new Text("ඔබේ ලෑන්ඩ් ඇලර්ට් ලියාපදිංචි කේතය", """
            ඔබේ කේතය: {code}

            ලියාපදිංචිය අවසන් කිරීමට මෙය ලෑන්ඩ් ඇලර්ට් පිටුවේ ඇතුළත් කරන්න. මෙය විනාඩි {minutes}ක් වලංගු වේ.

            ඔබ මෙය ඉල්ලුවේ නැත්නම් මෙම විද්‍යුත් තැපෑල නොසලකා හරින්න. කේතය නැතිව ගිණුමක් සෑදෙන්නේ නැත.
            """),
        "ta", new Text("உங்கள் லேண்ட் அலர்ட் பதிவுக் குறியீடு", """
            உங்கள் குறியீடு: {code}

            பதிவை முடிக்க இதை லேண்ட் அலர்ட் பக்கத்தில் உள்ளிடுங்கள். இது {minutes} நிமிடங்களுக்குச் செல்லுபடியாகும்.

            நீங்கள் இதைக் கேட்கவில்லை என்றால் இந்த மின்னஞ்சலைப் புறக்கணியுங்கள். குறியீடு இல்லாமல் கணக்கு உருவாக்கப்படாது.
            """))),
    ALREADY(Map.of(
        "en", new Text("You already have a LandAlert account", """
            Someone, probably you, tried to sign up with this address. It already has an account, so sign in instead.

            Forgot your password? You can set a new one from the sign-in page.

            If it was not you, ignore this email. Nothing has changed.
            """),
        "si", new Text("ඔබට දැනටමත් ලෑන්ඩ් ඇලර්ට් ගිණුමක් ඇත", """
            කවුරුන් හෝ, බොහෝ විට ඔබ, මෙම ලිපිනයෙන් ලියාපදිංචි වීමට උත්සාහ කළා. මෙයට දැනටමත් ගිණුමක් ඇති නිසා, ඒ වෙනුවට පිවිසෙන්න.

            මුරපදය අමතකද? පිවිසුම් පිටුවෙන් අලුත් එකක් සැකසිය හැකිය.

            ඒ ඔබ නොවේ නම් මෙම විද්‍යුත් තැපෑල නොසලකා හරින්න. කිසිවක් වෙනස් වී නැත.
            """),
        "ta", new Text("உங்களுக்கு ஏற்கனவே லேண்ட் அலர்ட் கணக்கு உள்ளது", """
            யாரோ ஒருவர், பெரும்பாலும் நீங்கள், இந்த முகவரியில் பதிவு செய்ய முயன்றார். இதற்கு ஏற்கனவே கணக்கு உள்ளதால், அதற்குப் பதிலாக உள்நுழையுங்கள்.

            கடவுச்சொல்லை மறந்துவிட்டீர்களா? உள்நுழைவுப் பக்கத்தில் புதியதை அமைக்கலாம்.

            அது நீங்கள் இல்லை என்றால் இந்த மின்னஞ்சலைப் புறக்கணியுங்கள். எதுவும் மாறவில்லை.
            """))),
    RESET(Map.of(
        "en", new Text("Your LandAlert password code", """
            Your code is {code}

            Type it on the LandAlert page to set a new password. It works for {minutes} minutes.

            If you did not ask for this, ignore this email. Your password stays the same.
            """),
        "si", new Text("ඔබේ ලෑන්ඩ් ඇලර්ට් මුරපද කේතය", """
            ඔබේ කේතය: {code}

            අලුත් මුරපදයක් සැකසීමට මෙය ලෑන්ඩ් ඇලර්ට් පිටුවේ ඇතුළත් කරන්න. මෙය විනාඩි {minutes}ක් වලංගු වේ.

            ඔබ මෙය ඉල්ලුවේ නැත්නම් මෙම විද්‍යුත් තැපෑල නොසලකා හරින්න. ඔබේ මුරපදය වෙනස් නොවේ.
            """),
        "ta", new Text("உங்கள் லேண்ட் அலர்ட் கடவுச்சொல் குறியீடு", """
            உங்கள் குறியீடு: {code}

            புதிய கடவுச்சொல்லை அமைக்க இதை லேண்ட் அலர்ட் பக்கத்தில் உள்ளிடுங்கள். இது {minutes} நிமிடங்களுக்குச் செல்லுபடியாகும்.

            நீங்கள் இதைக் கேட்கவில்லை என்றால் இந்த மின்னஞ்சலைப் புறக்கணியுங்கள். உங்கள் கடவுச்சொல் மாறாது.
            """)));

    record Text(String subject, String body) {
        String with(String code) {
            return body.replace("{code}", code).replace("{minutes}", String.valueOf(Codes.MINUTES));
        }
    }

    private final Map<String, Text> texts;

    MailText(Map<String, Text> texts) {
        this.texts = texts;
    }

    Text in(String language) {
        return texts.get(language);
    }
}
