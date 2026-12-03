package ru.sliva

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Проверяем чистую логику генерации: разбор существующего файла,
 * план вставок и повторный запуск. PSI здесь не участвует.
 */
class BemStyleGeneratorTest {

    private fun block(): BemMarkupModel.Block {

        val block = BemMarkupModel.Block("faq")

        block.element("__container")
        block.element("__title")
        block.element("__list")

        val item = block.element("__item")
        item.states.add("_is-active")

        block.element("__head")
        block.element("__name")

        val arrow = BemMarkupModel.Block("-arrow")
        arrow.element("__line")
        block.satellites["-arrow"] = arrow

        block.element("__info")
        block.element("__text")

        return block
    }

    @Test
    fun `новый файл содержит все элементы в порядке разметки`() {

        val text = BemStyleGenerator.renderNewFile(block())

        val order = listOf(
            "&__container", "&__title", "&__list", "&__item",
            "&__head", "&__name", "&__info", "&__text", "&-arrow"
        )

        var previous = -1

        for (selector in order) {
            val index = text.indexOf(selector)
            assertTrue("нет селектора $selector", index >= 0)
            assertTrue("$selector стоит не по порядку", index > previous)
            previous = index
        }

        assertTrue("состояние элемента не попало в файл", text.contains("&._is-active"))
        assertTrue("элемент дочернего блока не вложен", text.contains("&__line"))
    }

    @Test
    fun `повторный запуск ничего не добавляет`() {

        val model = block()
        val text = BemStyleGenerator.renderNewFile(model)
        val outline = BemScssOutline.parse(text, model.name)

        assertTrue("корень не найден", outline.hasRoot())
        assertEquals(emptyList<String>(), BemStyleGenerator.plan(model, outline).map { it.label })
    }

    @Test
    fun `дописываются только недостающие элементы`() {

        val existing = """
            .faq {
            ${'\t'}&__container {
            ${'\t'}${'\t'}padding: 0;
            ${'\t'}}

            ${'\t'}&__list {
            ${'\t'}${'\t'}display: grid;
            ${'\t'}}
            }
        """.trimIndent()

        val model = block()
        val outline = BemScssOutline.parse(existing, model.name)
        val additions = BemStyleGenerator.plan(model, outline)

        assertEquals(
            listOf("__title", "__item", "__head", "__name", "__info", "__text", "-arrow"),
            additions.map { it.label }
        )

        val updated = BemStyleGenerator.apply(existing, additions)

        assertTrue("написанное свойство пропало", updated.contains("display: grid;"))
        assertTrue("написанное свойство пропало", updated.contains("padding: 0;"))

        /* новый элемент встал между существующими, а не в конец */
        assertTrue(
            "порядок разметки не сохранён",
            updated.indexOf("&__title") in (updated.indexOf("&__container") + 1) until updated.indexOf("&__list")
        )

        /* второй прогон по обновлённому файлу уже пуст */
        val second = BemStyleGenerator.plan(model, BemScssOutline.parse(updated, model.name))
        assertEquals(emptyList<String>(), second.map { it.label })
    }

    @Test
    fun `модификатор дописывается внутрь существующего элемента`() {

        val existing = """
            .price {
            ${'\t'}&__item {
            ${'\t'}${'\t'}color: red;
            ${'\t'}}
            }
        """.trimIndent()

        val model = BemMarkupModel.Block("price")
        model.element("__item").modifiers.add("_hit")

        val outline = BemScssOutline.parse(existing, model.name)
        val additions = BemStyleGenerator.plan(model, outline)

        assertEquals(listOf("__item_hit"), additions.map { it.label })

        val updated = BemStyleGenerator.apply(existing, additions)
        val itemStart = updated.indexOf("&__item")
        val modifier = updated.indexOf("&_hit")

        assertTrue("модификатор не попал внутрь элемента", modifier > itemStart)
        assertTrue("модификатор вышел за пределы файла", modifier < updated.lastIndexOf("}"))
    }
}
