package dev.buddeck.core

/** Pure rule matching. Owner: modes and rules (M5). */
object RuleMatcher {

    fun firstMatch(rules: List<Rule>, context: RuleContext): Rule? =
        rules.firstOrNull { it.enabled && matches(it.trigger, context) }

    fun matches(trigger: RuleTrigger, context: RuleContext): Boolean = when (trigger.type) {
        RuleTriggerType.APP_FOREGROUND ->
            trigger.packageName != null && trigger.packageName == context.foregroundPackage

        RuleTriggerType.TIME_OF_DAY -> {
            val start = trigger.startMinute
            val end = trigger.endMinute
            val dayOk = trigger.days.isEmpty() || context.dayOfWeek in trigger.days
            dayOk && start != null && end != null && inWindow(context.minuteOfDay, start, end)
        }

        RuleTriggerType.BUDS_CONNECTED -> context.budsConnected

        RuleTriggerType.BATTERY_BELOW -> {
            val threshold = trigger.batteryPercent
            val lowest = context.battery.lowestBud
            threshold != null && lowest != null && lowest < threshold
        }
    }

    /** [start, end), crossing midnight when end < start. start == end means all day. */
    fun inWindow(minute: Int, start: Int, end: Int): Boolean = when {
        start == end -> true
        start < end -> minute in start until end
        else -> minute >= start || minute < end
    }

    fun validate(input: RuleInput): RuleInput {
        fun bad(msg: String): Nothing = throw BudDeckException(BudDeckErrorCode.INVALID_ARGUMENT, msg)
        if (input.name.isBlank()) bad("Rule name is empty")
        if (input.modeId.isBlank()) bad("Rule needs a mode")
        val t = input.trigger
        when (t.type) {
            RuleTriggerType.APP_FOREGROUND -> if (t.packageName.isNullOrBlank()) bad("App rule needs packageName")
            RuleTriggerType.TIME_OF_DAY -> {
                val range = 0 until 24 * 60
                if (t.startMinute == null || t.startMinute !in range) bad("startMinute must be 0..1439")
                if (t.endMinute == null || t.endMinute !in range) bad("endMinute must be 0..1439")
                if (t.days.any { it !in 0..6 }) bad("days must be 0..6")
            }
            RuleTriggerType.BUDS_CONNECTED -> Unit
            RuleTriggerType.BATTERY_BELOW ->
                if (t.batteryPercent == null || t.batteryPercent !in 1..100) bad("batteryPercent must be 1..100")
        }
        return input
    }
}
