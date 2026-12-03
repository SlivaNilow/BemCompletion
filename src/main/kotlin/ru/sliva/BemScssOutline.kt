package ru.sliva

/**
 * Разметка существующего style.scss по строкам: где корневой селектор,
 * какие & -секции в нём есть и на каких строках они заканчиваются.
 *
 * Нужен, чтобы дописывать недостающее вставками и не переписывать
 * ни одной существующей строки.
 */
class BemScssOutline private constructor(
    val lines: List<String>,
    val rootName: String?,
    val rootOpenLine: Int,
    val rootCloseLine: Int,
    val entries: List<Entry>
) {

    class Entry(
        val suffix: String,
        val openLine: Int,
        val closeLine: Int,
        val children: List<Entry>
    )

    fun entry(suffix: String): Entry? = entries.firstOrNull { it.suffix == suffix }

    fun hasRoot(): Boolean = rootOpenLine >= 0

    companion object {

        fun parse(text: String, expectedRoot: String? = null): BemScssOutline {

            val lines = text.lines()

            var depth = 0
            var rootName: String? = null
            var rootOpen = -1
            var rootClose = -1

            val stack = ArrayList<MutableEntry>()
            val entries = ArrayList<MutableEntry>()

            for ((index, rawLine) in lines.withIndex()) {

                val line = stripComment(rawLine).trim()

                if (line.isEmpty()) {
                    continue
                }

                val opens = line.count { it == '{' }
                val closes = line.count { it == '}' }

                if (opens > 0) {

                    val selector = line.substringBefore("{").trim()

                    if (depth == 0 && rootOpen < 0 && selector.startsWith(".")) {

                        val name = selector
                            .removePrefix(".")
                            .substringBefore(" ")
                            .substringBefore(",")
                            .substringBefore(":")

                        if (expectedRoot == null || name == expectedRoot) {
                            rootName = name
                            rootOpen = index
                        }
                    } else if (rootOpen >= 0 && depth >= 1) {

                        val suffix = suffixOf(selector)

                        if (suffix != null) {
                            val entry = MutableEntry(suffix, index, depth)

                            if (depth == 1) {
                                entries.add(entry)
                            } else {
                                stack.lastOrNull { it.depth == depth - 1 }?.children?.add(entry)
                            }

                            stack.add(entry)
                        }
                    }
                }

                val previousDepth = depth
                depth += opens - closes

                if (rootOpen >= 0 && rootClose < 0 && previousDepth > 0 && depth == 0) {
                    rootClose = index
                }

                while (stack.isNotEmpty() && depth <= stack.last().depth) {
                    stack.removeAt(stack.lastIndex).closeLine = index
                }
            }

            return BemScssOutline(
                lines = lines,
                rootName = rootName,
                rootOpenLine = rootOpen,
                rootCloseLine = if (rootClose >= 0) rootClose else lines.lastIndex,
                entries = entries.map { it.toEntry() }
            )
        }

        private fun stripComment(line: String): String {
            val index = line.indexOf("//")
            return if (index >= 0) line.substring(0, index) else line
        }

        private fun suffixOf(selector: String): String? {

            val cleaned = selector.substringBefore(",").trim()

            if (!cleaned.startsWith("&")) {
                return null
            }

            /* "&._is-active" — состояние элемента, суффикс берём без точки */
            val tail = cleaned
                .removePrefix("&")
                .trim()
                .removePrefix(".")

            if (tail.isEmpty() || !(tail.startsWith("_") || tail.startsWith("-"))) {
                return null
            }

            val stop = tail.indexOfFirst { it == ' ' || it == ':' || it == '.' || it == '[' }

            return (if (stop >= 0) tail.substring(0, stop) else tail).takeIf { it.isNotBlank() }
        }
    }

    private class MutableEntry(
        val suffix: String,
        val openLine: Int,
        val depth: Int
    ) {
        val children = ArrayList<MutableEntry>()
        var closeLine: Int = openLine

        fun toEntry(): Entry = Entry(
            suffix = suffix,
            openLine = openLine,
            closeLine = closeLine,
            children = children.map { it.toEntry() }
        )
    }
}
