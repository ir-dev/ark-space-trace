package ark.spacetrace.learning

/**
 * The misconceptions the brief lists, checked explicitly over all lesson text a child can see or
 * hear. Two kinds of rule:
 * - FORBIDDEN: a statement that must never be made as a fact. A sentence may mention the idea only
 *   to correct it (it then contains a correcting word such as "not", "myth", "isn't").
 * - REQUIRED: the lesson on a topic must actually teach the correct idea.
 */
object Misconceptions {

    fun texts(l: Lesson): List<String> = buildList {
        add(l.title); add(l.objective); add(l.limits); add(l.tryTogether); addAll(l.recap)
        for (s in l.screens) {
            add(s.title); add(s.simple); s.detail?.let(::add); s.narration?.let(::add); s.limits?.let(::add)
            s.example?.text?.let(::add)
            s.check?.let { c -> add(c.question); c.options.filter { it.correct }.forEach { add(it.text); add(it.explanation) }; c.options.forEach { add(it.explanation) } }
            when (val i = s.interaction) {
                is ChoiceInteraction -> i.choices.forEach { add(it.consequence) }
                is SliderInteraction -> i.bands.forEach { add(it.text) }
                is SequenceInteraction -> i.steps.forEach { add(it.text) }
                is RevealInteraction -> i.parts.forEach { add(it.text); it.detail?.let(::add) }
                is SortInteraction -> i.items.forEach { add(it.explanation) }
                else -> {}
            }
        }
    }

    fun sentences(l: Lesson) = texts(l).flatMap { it.split(Regex("(?<=[.!?])\\s+")) }

    private val correcting = Regex("""\b(not|no longer|isn't|aren't|doesn't|don't|never|myth|people (often )?think|some people say|wrong idea|but)\b""", RegexOption.IGNORE_CASE)

    private val forbidden = listOf(
        "no gravity in space" to Regex("""\bno gravity\b|\bzero gravity\b|gravity (stops|switches off|disappears|is gone)""", RegexOption.IGNORE_CASE),
        "centrifugal/outward force balancing gravity" to Regex("""centrifugal|outward force (balances|cancels)|balances? gravity""", RegexOption.IGNORE_CASE),
        "everything burns up on re-entry" to Regex("""(everything|all of it|it all|completely) burns? up""", RegexOption.IGNORE_CASE),
        "GPS satellites photograph or track the phone" to Regex("""gps satellites? (take|takes|see|sees|track|tracks|watch|watches)|(phone|receiver) (sends|transmits|tells) (its|your) (position|location) to (the )?(gps )?satellites?""", RegexOption.IGNORE_CASE),
        "sound travels through space" to Regex("""sound (travels|moves|goes) (through|across) (space|the vacuum)""", RegexOption.IGNORE_CASE),
        "blink pattern identifies a satellite" to Regex("""(blink|blinking|flashing) (pattern )?(proves|tells you|means it is|identifies)""", RegexOption.IGNORE_CASE),
        "height alone gets you to orbit" to Regex("""(just|only) (need to )?go (high|up) enough|high enough (to stay|and you're in orbit)""", RegexOption.IGNORE_CASE),
        "breathable air outside the station" to Regex("""(breathe|breathable air) outside""", RegexOption.IGNORE_CASE),
        "the app sees or detects satellites live" to Regex("""(we|the app|this app) (can )?(see|sees|detect|detects|track|tracks) (every|all) """, RegexOption.IGNORE_CASE),
    )

    /** topic → (description, every pattern must appear somewhere in that topic's lesson text). */
    private val required: Map<Int, Pair<String, List<Regex>>> = mapOf(
        1 to ("natural vs artificial satellites, Moon as natural" to listOf(Regex("natural", RegexOption.IGNORE_CASE), Regex("artificial|built by people|people (built|made)", RegexOption.IGNORE_CASE), Regex("\\bMoon\\b"))),
        2 to ("gravity acts; sideways motion while falling" to listOf(Regex("gravity", RegexOption.IGNORE_CASE), Regex("sideways", RegexOption.IGNORE_CASE), Regex("fall", RegexOption.IGNORE_CASE))),
        3 to ("rocket gives height AND sideways speed; stages" to listOf(Regex("sideways", RegexOption.IGNORE_CASE), Regex("stage", RegexOption.IGNORE_CASE), Regex("(not|isn't) enough|both", RegexOption.IGNORE_CASE))),
        4 to ("geostationary = circular equatorial; not all high satellites stay over one place" to listOf(Regex("equator", RegexOption.IGNORE_CASE), Regex("geostationary", RegexOption.IGNORE_CASE), Regex("polar", RegexOption.IGNORE_CASE), Regex("sun-synchronous", RegexOption.IGNORE_CASE), Regex("not every|not all|doesn't stay|does not stay", RegexOption.IGNORE_CASE))),
        7 to ("batteries for eclipse; not all spacecraft are solar" to listOf(Regex("batter", RegexOption.IGNORE_CASE), Regex("shadow|eclipse", RegexOption.IGNORE_CASE), Regex("not all|not every|some (spacecraft|space probes|satellites) (use|carry)", RegexOption.IGNORE_CASE))),
        8 to ("radio waves are not visible light; sound does not cross vacuum" to listOf(Regex("radio", RegexOption.IGNORE_CASE), Regex("command", RegexOption.IGNORE_CASE))),
        9 to ("receiver works out its own position; 4 signals incl. clock" to listOf(Regex("(works out|figures out|calculates|estimates) (its|their|your) own (position|place|location)", RegexOption.IGNORE_CASE), Regex("four|4 ", RegexOption.IGNORE_CASE), Regex("clock", RegexOption.IGNORE_CASE))),
        10 to ("optical/infrared/radar; not every satellite" to listOf(Regex("infrared", RegexOption.IGNORE_CASE), Regex("radar", RegexOption.IGNORE_CASE), Regex("cloud", RegexOption.IGNORE_CASE))),
        11 to ("reaction wheel; lesson doesn't command a real spacecraft" to listOf(Regex("reaction wheel", RegexOption.IGNORE_CASE), Regex("(does not|doesn't|won't|cannot|can't) (move|control|command|steer)", RegexOption.IGNORE_CASE))),
        12 to ("station is a satellite; shared free fall; air only inside" to listOf(Regex("free fall|falling together|fall together", RegexOption.IGNORE_CASE), Regex("inside", RegexOption.IGNORE_CASE), Regex("air", RegexOption.IGNORE_CASE))),
        13 to ("sunlight, darkness, horizon, Earth's shadow" to listOf(Regex("shadow", RegexOption.IGNORE_CASE), Regex("dark", RegexOption.IGNORE_CASE), Regex("horizon", RegexOption.IGNORE_CASE), Regex("sun", RegexOption.IGNORE_CASE))),
        14 to ("altitude vs range from an observing point" to listOf(Regex("altitude|how high", RegexOption.IGNORE_CASE), Regex("distance", RegexOption.IGNORE_CASE), Regex("kilometres|km", RegexOption.IGNORE_CASE))),
        15 to ("payloads, inactive payloads, rocket bodies, fragments; too small to track" to listOf(Regex("rocket bod", RegexOption.IGNORE_CASE), Regex("fragment|pieces", RegexOption.IGNORE_CASE), Regex("too small", RegexOption.IGNORE_CASE))),
        16 to ("some material survives re-entry; disposal options" to listOf(Regex("(some|parts|pieces).{0,40}(survive|reach the ground|land)", RegexOption.IGNORE_CASE), Regex("graveyard", RegexOption.IGNORE_CASE), Regex("drag|air", RegexOption.IGNORE_CASE))),
        17 to ("observations → catalogue → predictions; 'We don't know yet'" to listOf(Regex("predict", RegexOption.IGNORE_CASE), Regex("We don't know yet", RegexOption.IGNORE_CASE))),
        18 to ("appearance alone rarely proves identity" to listOf(Regex("star", RegexOption.IGNORE_CASE), Regex("planet", RegexOption.IGNORE_CASE), Regex("meteor", RegexOption.IGNORE_CASE), Regex("(rarely|can't|cannot|not always).{0,40}(prove|sure|tell)", RegexOption.IGNORE_CASE))),
    )

    fun forbiddenProblems(bundle: ContentBundle): List<String> = bundle.lessons.flatMap { l ->
        sentences(l).flatMap { s -> forbidden.filter { (_, re) -> re.containsMatchIn(s) && !correcting.containsMatchIn(s) }.map { "${l.id}: [${it.first}] \"$s\"" } }
    }

    fun requiredProblems(bundle: ContentBundle): List<String> = required.flatMap { (topic, rule) ->
        val lessons = bundle.lessons.filter { topic in it.topics }
        if (lessons.isEmpty()) return@flatMap listOf("topic $topic has no lesson")
        val all = lessons.flatMap(::texts).joinToString(" ")
        rule.second.filter { !it.containsMatchIn(all) }.map { "topic $topic (${rule.first}): missing /${it.pattern}/" }
    }
}
