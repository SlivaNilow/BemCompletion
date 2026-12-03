package ru.sliva

/**
 * Сборка недостающих кусков style.scss по модели разметки.
 *
 * Существующие строки не переписываются: план состоит только из вставок,
 * а новый селектор ставится после ближайшего соседа, который в файле уже есть,
 * чтобы файл держался в порядке разметки.
 */
object BemStyleGenerator {

    private const val INDENT = "\t"

    class Addition(
        val label: String,
        val afterLine: Int,
        val lines: List<String>
    )

    fun renderNewFile(block: BemMarkupModel.Block): String {

        val body = ArrayList<String>()

        for (state in block.states) {
            body += render("&.$state", 1)
        }

        for (element in block.elements.values) {
            body += renderElement(element, 1)
        }

        for (satellite in block.satellites.values) {
            body += renderSatellite(satellite, 1)
        }

        return buildString {
            append(".").append(block.name).append(" {").append("\n")
            body.forEach { append(it).append("\n") }
            append("}").append("\n")
        }
    }

    fun plan(block: BemMarkupModel.Block, outline: BemScssOutline): List<Addition> {

        val additions = ArrayList<Addition>()
        var anchor = outline.rootOpenLine

        for (element in block.elements.values) {

            val existing = outline.entry(element.suffix)

            if (existing == null) {
                additions += Addition(
                    label = element.suffix,
                    afterLine = anchor,
                    lines = renderElement(element, 1)
                )
                continue
            }

            anchor = existing.closeLine
            additions += nestedAdditions(element, existing, 2)
        }

        for (satellite in block.satellites.values) {

            val existing = outline.entry(satellite.name)

            if (existing == null) {
                additions += Addition(
                    label = satellite.name,
                    afterLine = anchor,
                    lines = renderSatellite(satellite, 1)
                )
                continue
            }

            anchor = existing.closeLine

            var innerAnchor = existing.openLine

            for (element in satellite.elements.values) {

                val existingChild = existing.children.firstOrNull { it.suffix == element.suffix }

                if (existingChild == null) {
                    additions += Addition(
                        label = satellite.name + element.suffix,
                        afterLine = innerAnchor,
                        lines = renderElement(element, 2)
                    )
                    continue
                }

                innerAnchor = existingChild.closeLine
                additions += nestedAdditions(element, existingChild, 3)
            }
        }

        return additions
    }

    /** модификаторы и состояния, которых нет внутри уже описанного элемента */
    private fun nestedAdditions(
        element: BemMarkupModel.Element,
        existing: BemScssOutline.Entry,
        depth: Int
    ): List<Addition> {

        val result = ArrayList<Addition>()
        val anchor = existing.children.lastOrNull()?.closeLine ?: existing.openLine

        for (modifier in element.modifiers) {
            if (existing.children.none { it.suffix == modifier }) {
                result += Addition(
                    label = element.suffix + modifier,
                    afterLine = anchor,
                    lines = render("&$modifier", depth)
                )
            }
        }

        for (state in element.states) {
            if (existing.children.none { it.suffix == state }) {
                result += Addition(
                    label = element.suffix + state,
                    afterLine = anchor,
                    lines = render("&.$state", depth)
                )
            }
        }

        return result
    }

    private fun renderElement(element: BemMarkupModel.Element, depth: Int): List<String> {

        val nested = ArrayList<String>()

        for (modifier in element.modifiers) {
            nested += render("&$modifier", depth + 1)
        }

        for (state in element.states) {
            nested += render("&.$state", depth + 1)
        }

        return render("&${element.suffix}", depth, nested)
    }

    private fun renderSatellite(satellite: BemMarkupModel.Block, depth: Int): List<String> {

        val nested = ArrayList<String>()

        for (state in satellite.states) {
            nested += render("&.$state", depth + 1)
        }

        for (element in satellite.elements.values) {
            nested += renderElement(element, depth + 1)
        }

        return render("&${satellite.name}", depth, nested)
    }

    private fun render(selector: String, depth: Int, nested: List<String> = emptyList()): List<String> {

        val indent = INDENT.repeat(depth)
        val result = ArrayList<String>()

        result += "$indent$selector {"

        if (nested.isEmpty()) {
            result += ""
        } else {
            result += nested
        }

        result += "$indent}"
        result += ""

        return result
    }

    /** применение плана снизу вверх, чтобы номера строк оставались верными */
    fun apply(text: String, additions: List<Addition>): String {

        val lines = text.lines().toMutableList()

        additions
            .groupBy { it.afterLine }
            .toSortedMap(compareByDescending { it })
            .forEach { (afterLine, group) ->
                val insertAt = (afterLine + 1).coerceIn(0, lines.size)
                lines.addAll(insertAt, group.flatMap { it.lines })
            }

        return lines.joinToString("\n")
    }
}
