package net.thunderbird.feature.mail.message.composer.response

/**
 * Extracts the original subject by ignoring leading response/forward markers and `[XX]` mailing-list tags.
 *
 * Moved from `com.fsck.k9.helper.Utility.stripSubject`.
 */
public object SubjectStripper {
    //   (non-breaking space) happens to be used by French MUAs.
    // No leading ^ anchor so mailing-list tags can be skipped, e.g. "Re: [foo] Re: RE : [foo] blah".
    private val responsePattern = Regex(
        "((Re|Fw|Fwd|Aw|Réf\\.)(\\[\\d+\\])?[\\u00A0 ]?: *)+",
        RegexOption.IGNORE_CASE,
    )

    /** Mailing-list tag pattern to match strings like "[foobar] ". */
    private val tagPattern = Regex("\\[[-_a-z0-9]+\\] ", RegexOption.IGNORE_CASE)

    private fun nextMarkerEnd(subject: String, from: Int, tag: String?): Int? {
        val match = if (from < subject.length - 1) responsePattern.find(subject, from) else null
        val end = match?.takeIf { it.range.first == from }?.let { it.range.last + 1 }
        return end?.takeIf { tag == null || subject.regionMatches(it, tag, 0, tag.length) }
    }

    @Suppress("CyclomaticComplexMethod", "NestedBlockDepth")
    public fun strip(subject: String): String {
        var lastPrefix = 0

        val tagMatch = tagPattern.find(subject, 0)
        var tag: String? = null
        var tagPresent = false
        var tagStripped = false
        if (tagMatch != null) {
            tagPresent = true
            if (tagMatch.range.first == 0) {
                tag = tagMatch.value
                lastPrefix = tagMatch.range.last + 1
                tagStripped = true
            }
        }

        while (true) {
            // Only markers exactly at lastPrefix count, so markers inside the real subject are kept.
            val end = nextMarkerEnd(subject, lastPrefix, tag.takeIf { tagPresent }) ?: break

            lastPrefix = end

            if (tagPresent) {
                tagStripped = false
                if (tag == null) {
                    if (tagMatch!!.range.first == lastPrefix) {
                        tag = tagMatch.value
                        lastPrefix += tag.length
                        tagStripped = true
                    }
                } else if (lastPrefix < subject.length - 1 && subject.startsWith(tag, lastPrefix)) {
                    lastPrefix += tag.length
                    tagStripped = true
                }
            }
        }

        if (tagStripped && tag != null) {
            lastPrefix -= tag.length
        }
        return if (lastPrefix > -1 && lastPrefix < subject.length - 1) {
            subject.substring(lastPrefix).trim()
        } else {
            subject.trim()
        }
    }
}
