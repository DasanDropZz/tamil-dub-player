package com.example.tamildub.dub

/**
 * Turns book-style Tamil into everyday spoken Tamil with simple word rules.
 * It only changes common endings and words; it cannot fix a wrong translation.
 */
object Colloquial {

    // Order matters: longer / more specific rules come first.
    private val rules = listOf(
        "க்கிறார்கள்" to "க்காங்க",
        "க்கிறீர்கள்" to "க்கீங்க",
        "க்கிறார்" to "க்காரு",
        "க்கிறேன்" to "க்கேன்",
        "க்கிறோம்" to "க்கோம்",
        "க்கிறான்" to "க்கான்",
        "க்கிறாள்" to "க்கா",
        "க்கிறாய்" to "க்கே",
        "க்கிறது" to "க்குது",
        "க்கின்றன" to "க்குது",
        "வருகிறார்கள்" to "வராங்க",
        "வருகிறீர்கள்" to "வர்றீங்க",
        "வருகிறேன்" to "வர்றேன்",
        "வருகிறார்" to "வராரு",
        "வருகிறது" to "வருது",
        "கிறார்கள்" to "றாங்க",
        "கிறீர்கள்" to "றீங்க",
        "கிறார்" to "றாரு",
        "கிறேன்" to "றேன்",
        "கிறோம்" to "றோம்",
        "கிறான்" to "றான்",
        "கிறாள்" to "றா",
        "கிறாய்" to "றே",
        "கிறது" to "குது",
        "கின்றன" to "குது",
        "இல்லை" to "இல்ல",
        "வேண்டும்" to "வேணும்",
        "வேண்டாம்" to "வேணாம்",
        "அவர்கள்" to "அவங்க",
        "நீங்கள்" to "நீங்க",
        "நாங்கள்" to "நாங்க",
        "என்னுடைய" to "என்னோட",
        "உங்களுடைய" to "உங்களோட",
        "அவருடைய" to "அவரோட",
        "அவளுடைய" to "அவளோட",
        "எங்களுடைய" to "எங்களோட",
        "மிகவும்" to "ரொம்ப",
        " என்று" to "னு",
    )

    private val yes = Regex("(^|\\s)ஆம்(?=$|[\\s,.!?])")

    fun convert(text: String): String {
        var s = text
        for ((formal, spoken) in rules) s = s.replace(formal, spoken)
        s = yes.replace(s) { it.groupValues[1] + "ஆமா" }
        return s
    }
}
