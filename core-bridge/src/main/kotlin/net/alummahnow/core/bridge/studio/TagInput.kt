package net.alummahnow.core.bridge.studio

/** Why text stays in the tag box instead of becoming tags. */
enum class TagProblem { TOO_LONG, TOO_MANY }

/**
 * A tag box: the [tags] it has and the [text] being typed. Text that can't be a tag stays in [text], never cut and never
 * lost, and [problems] says why. Every change makes a new value, so a form can keep it like any other field.
 */
data class TagInput(val tags: List<String> = emptyList(), val text: String = "") {
    private val keys: Set<String> get() = tags.mapTo(HashSet(), TagRules::key)

    /** Why the text can't be added as it is now. */
    val problems: Set<TagProblem>
        get() {
            if (text.isBlank()) return emptySet()
            val fresh = TagRules.list(TagRules.parse(text)).filter { TagRules.key(it) !in keys }
            val (long, fitting) = fresh.partition(TagRules::tooLong)
            return buildSet {
                if (long.isNotEmpty()) add(TagProblem.TOO_LONG)
                if (fitting.isNotEmpty() && tags.size + fitting.size > TagRules.MAX_COUNT) add(TagProblem.TOO_MANY)
            }
        }

    /** The tag being typed, which suggestions are looked up for; empty when there is none, or it is too long to be one. */
    val query: String get() = lastPiece?.tag?.takeUnless(TagRules::tooLong).orEmpty()

    private val lastPiece: TagRules.Piece? get() = TagRules.pieces(text).lastOrNull()?.takeIf { it.end == text.length }

    val isFull: Boolean get() = tags.size >= TagRules.MAX_COUNT

    operator fun contains(tag: String): Boolean = TagRules.key(tag) in keys

    /**
     * The box after an edit. A typed separator or hash adds the tags before it; a paste with any of them adds all of its
     * tags. Without one the text is only text, so shortening a tag that was too long does not add it halfway.
     */
    fun typed(new: String): TagInput {
        val prefix = text.commonPrefixWith(new).length
        val suffix = text.drop(prefix).commonSuffixWith(new.drop(prefix)).length
        val inserted = prefix until new.length - suffix
        val boundary = inserted.firstOrNull { TagRules.isBoundary(new, it) } ?: return copy(text = new.trimStart())
        if (inserted.count() > 1) return add(new)
        val after = if (TagRules.isSeparator(new[boundary])) boundary + 1 else boundary
        return add(new.substring(0, after), keep = new.substring(after).trimStart())
    }

    /** The box after Enter, leaving it, or Save: everything that can be a tag is one. */
    fun committed(): TagInput = add(text)

    private fun add(written: String, keep: String = ""): TagInput {
        val added = tags.toMutableList()
        val known = keys.toMutableSet()
        val left = mutableListOf<TagRules.Piece>()
        TagRules.pieces(written).forEach { piece ->
            if (!known.add(TagRules.key(piece.tag))) return@forEach
            if (TagRules.tooLong(piece.tag) || added.size >= TagRules.MAX_COUNT) left += piece else added += piece.tag
        }
        val text = left.joinToString(", ") { it.tag }
        return TagInput(added, if (keep.isEmpty() || left.isEmpty()) text + keep + left.ending(written) else "$text, $keep")
    }

    /** What stays keeps the separator that was behind it, or the next tag would run into it. */
    private fun List<TagRules.Piece>.ending(written: String): String {
        val next = lastOrNull()?.let { written.getOrNull(it.end) } ?: return ""
        return if (TagRules.isSeparator(next) && !next.isWhitespace()) next.toString() else ","
    }

    /** A suggestion was picked. With [replacesTyped] it completes the tag being typed, which goes. */
    fun pick(tag: String, replacesTyped: Boolean = false): TagInput {
        val clean = TagRules.clean(tag)
        val canAdd = clean in this || !isFull
        if (clean.isEmpty() || TagRules.tooLong(clean) || !canAdd) return this
        val typed = lastPiece.takeIf { replacesTyped }
        val rest = if (typed == null) text else before(typed)
        return TagInput(if (clean in this) tags else tags + clean, rest)
    }

    /** What is in the box before [piece], with a separator at its end. */
    private fun before(piece: TagRules.Piece): String {
        val rest = text.substring(0, piece.start).trimEnd()
        return if (rest.isEmpty() || TagRules.isSeparator(rest.last())) rest else "$rest,"
    }

    /** Add all: as many of [suggested] as there is room for. */
    fun pickAll(suggested: List<String>): TagInput = suggested.fold(this) { box, tag -> box.pick(tag) }

    fun without(tag: String): TagInput = copy(tags = tags - tag)

    /** Backspace in an empty box. */
    fun withoutLast(): TagInput = if (text.isEmpty()) copy(tags = tags.dropLast(1)) else this

    companion object {
        /** A box with the tags an item has already. */
        fun of(tags: List<String>): TagInput = TagInput(TagRules.list(tags))
    }
}
