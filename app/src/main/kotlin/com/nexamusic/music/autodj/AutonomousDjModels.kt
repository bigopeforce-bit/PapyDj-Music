package com.nexamusic.music.autodj

enum class DjGenre(val label: String, val emoji: String, val description: String) {
    AFROBEATS("Afrobeats", "🔥", "Modern African pop and dance grooves"),
    AMAPIANO("Amapiano", "🎹", "Log drums, piano and deep grooves"),
    NIGERIAN_STREET("Nigerian Street Pop", "🇳🇬", "Street-hop, zanku and street anthems"),
    AFRO_HOUSE("Afro House", "🌍", "Driving African house rhythms"),
    DANCEHALL("African Dancehall", "🔊", "Dancehall and Afro-dance energy"),
    HIP_HOP("Hip-Hop", "🎤", "Rap, trap and hip-hop"),
    RNB("R&B", "💜", "Smooth rhythm and blues"),
    GOSPEL("Gospel", "🙌", "Gospel and praise music"),
    HIGHLIFE("Highlife", "🥁", "Classic and modern highlife"),
    REGGAE("Reggae", "🌴", "Reggae and roots"),
    OLD_SCHOOL("Old School", "📀", "Throwbacks and classics"),
    EDM("EDM", "⚡", "Electronic dance music"),
    DETTY_DECEMBER("Detty December", "🎉", "High-energy festive party mix"),
    INTERNATIONAL("International Hits", "🌎", "Popular international sounds"),
    MIXED("Mixed Genre", "🎶", "Let the AI blend selected styles")
}

enum class DjMixStyle(val label: String, val description: String) {
    CLUB("Club DJ", "Bold, dance-floor transitions"),
    RADIO("Radio Mix", "Tidy, broadcast-style flow"),
    NONSTOP("Nonstop Party", "Continuous party momentum"),
    SMOOTH("Smooth Blend", "Longer, gentle transitions"),
    HYPE("Vocal & Hype", "Optional DJ tags and hype samples"),
    AI_CREATIVE("AI Creative", "Let the DJ choose the best technique")
}

enum class DjEnergy(val label: String, val description: String, val minEnergy: Float?) {
    CHILL("Chill", "Relaxed and laid-back", 0.15f),
    BALANCED("Balanced", "Natural energy progression", 0.35f),
    EXPLOSIVE("Explosive", "High-energy party selection", 0.65f)
}

enum class DjDuration(val label: String, val seconds: Long?) {
    MIN_15("15 min", 900L),
    MIN_30("30 min", 1800L),
    MIN_45("45 min", 2700L),
    MIN_60("60 min", 3600L),
    MIN_90("90 min", 5400L),
    MIN_120("120 min", 7200L),
    CONTINUOUS("Continuous", null)
}

data class AutonomousDjConfig(
    val genres: Set<DjGenre>,
    val style: DjMixStyle,
    val energy: DjEnergy,
    val duration: DjDuration,
    val includeHype: Boolean = true,
    val preferLocalLibrary: Boolean = false
) {
    fun toPrompt(): String {
        val genreText = genres.joinToString(", ") { it.label }
        val durationText = duration.seconds?.let { "${it / 60} minutes" } ?: "continuous playback"
        val energyText = when (energy) {
            DjEnergy.CHILL -> "relaxed, low-pressure energy"
            DjEnergy.BALANCED -> "a balanced progression from opener to peak and closer"
            DjEnergy.EXPLOSIVE -> "high-energy, danceable party tracks and a strong peak"
        }
        val styleText = when (style) {
            DjMixStyle.CLUB -> "club DJ style"
            DjMixStyle.RADIO -> "radio mix style"
            DjMixStyle.NONSTOP -> "nonstop party style"
            DjMixStyle.SMOOTH -> "smooth blend style"
            DjMixStyle.HYPE -> "vocal and hype DJ style"
            DjMixStyle.AI_CREATIVE -> "the most musically appropriate creative DJ style"
        }
        return "Create a $durationText mixtape combining $genreText. " +
            "Prioritise $energyText. Use $styleText. Arrange a coherent musical journey " +
            "with opener, rising section, peak and closer where appropriate. Avoid duplicate tracks."
    }
}
