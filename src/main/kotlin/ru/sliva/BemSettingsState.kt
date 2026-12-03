package ru.sliva

import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import java.util.UUID

@Service(Service.Level.PROJECT)
@State(
    name = "BemSettings",
    storages = [Storage("bem-settings.xml")]
)
class BemSettingsState : PersistentStateComponent<BemSettingsState.State> {

    data class State(
        var dictionary: String = """
-
__
__container._container
__wrapper
__box
__title._h2
__list
__item
__desc
__text
__button._button
__image._image
__icon._icon
""".trim(),
        var ignoredTags: String = "body",
        var ignoredClasses: String = "app",
        var emmetPrefixes: String = """
button[type="button"] | ._button
h1 | ._h1
h2 | ._h2
h3 | ._h3
h4 | ._h4
h5 | ._h5
h6 | ._h6
""".trim(),
        var sourcePath: String = "",
        var templateFileNames: String = "template.php",
        var learningFile: String = ".bem-completion.json",
        var learningProfileId: String = UUID.randomUUID().toString(),
        var excludedPaths: String = "",
        var elementSeparator: String = "__",
        var modifierSeparator: String = "_",
        var javaScriptPrefixes: String = "js-",
        var utilityPrefixes: String = "_",
        var libraryPrefixes: String = "swiper\nslick",
        var ignoredLearnedPatterns: String = "",
        var autoPopupAfterInsert: Boolean = false,
        var stateClasses: String = """
_is-active
_is-hidden
_is-open
_is-disabled
_is-fixed
_is-lock
""".trim(),
        var styleFileNames: String = "style.scss"
    )

    private var state = State()

    override fun getState(): State = state

    override fun loadState(state: State) {
        this.state = state
    }

    fun getDictionaryList(): List<String> {
        return toList(state.dictionary)
    }

    fun getIgnoredTags(): Set<String> {
        return toList(state.ignoredTags)
            .map { it.lowercase() }
            .toSet()
    }

    fun getIgnoredClasses(): Set<String> {
        return toList(state.ignoredClasses).toSet()
    }

    fun getEmmetPrefixes(): Map<String, String> {
        return toList(state.emmetPrefixes)
            .mapNotNull { row ->
                val parts = row.split("|", limit = 2)
                val prefix = parts.getOrNull(0)?.trim().orEmpty()
                val selector = parts.getOrNull(1)?.trim().orEmpty()

                if (prefix.isEmpty() || selector.isEmpty()) {
                    null
                } else {
                    selector to prefix
                }
            }
            .toMap()
    }

    fun getDictionaryText(): String = state.dictionary

    fun setDictionaryText(value: String) {
        state.dictionary = value
    }

    fun getIgnoredTagsText(): String = state.ignoredTags

    fun setIgnoredTagsText(value: String) {
        state.ignoredTags = value
    }

    fun getIgnoredClassesText(): String = state.ignoredClasses

    fun setIgnoredClassesText(value: String) {
        state.ignoredClasses = value
    }

    fun getEmmetPrefixesText(): String = state.emmetPrefixes

    fun setEmmetPrefixesText(value: String) {
        state.emmetPrefixes = value
    }

    fun getSourcePath(): String = state.sourcePath

    fun setSourcePath(value: String) {
        state.sourcePath = value.trim()
    }

    fun getTemplateFileNamesText(): String = state.templateFileNames

    fun setTemplateFileNamesText(value: String) {
        state.templateFileNames = value.trim()
    }

    fun getTemplateFileNames(): Set<String> = toList(state.templateFileNames).toSet()

    fun getLearningFile(): String = state.learningFile

    fun setLearningFile(value: String) {
        state.learningFile = value.trim()
    }

    fun getLearningProfileId(): String {
        if (state.learningProfileId.isBlank()) {
            state.learningProfileId = UUID.randomUUID().toString()
        }
        return state.learningProfileId
    }

    fun getExcludedPathsText(): String = state.excludedPaths

    fun setExcludedPathsText(value: String) {
        state.excludedPaths = value.trim()
    }

    fun getExcludedPaths(): List<String> = toList(state.excludedPaths)

    fun getElementSeparator(): String = state.elementSeparator.ifBlank { "__" }

    fun setElementSeparator(value: String) {
        state.elementSeparator = value.trim()
    }

    fun getModifierSeparator(): String = state.modifierSeparator.ifBlank { "_" }

    fun setModifierSeparator(value: String) {
        state.modifierSeparator = value.trim()
    }

    fun getJavaScriptPrefixesText(): String = state.javaScriptPrefixes

    fun setJavaScriptPrefixesText(value: String) {
        state.javaScriptPrefixes = value.trim()
    }

    fun getJavaScriptPrefixes(): List<String> = toList(state.javaScriptPrefixes)

    fun getUtilityPrefixesText(): String = state.utilityPrefixes

    fun setUtilityPrefixesText(value: String) {
        state.utilityPrefixes = value.trim()
    }

    fun getUtilityPrefixes(): List<String> = toList(state.utilityPrefixes)

    fun getLibraryPrefixesText(): String = state.libraryPrefixes

    fun setLibraryPrefixesText(value: String) {
        state.libraryPrefixes = value.trim()
    }

    fun getLibraryPrefixes(): List<String> = toList(state.libraryPrefixes)

    fun getIgnoredLearnedPatternsText(): String = state.ignoredLearnedPatterns

    fun setIgnoredLearnedPatternsText(value: String) {
        state.ignoredLearnedPatterns = value.trim()
    }

    fun getIgnoredLearnedPatterns(): Set<String> =
        toList(state.ignoredLearnedPatterns).toSet()

    fun isAutoPopupAfterInsert(): Boolean = state.autoPopupAfterInsert

    fun setAutoPopupAfterInsert(value: Boolean) {
        state.autoPopupAfterInsert = value
    }

    fun getStateClassesText(): String = state.stateClasses

    fun setStateClassesText(value: String) {
        state.stateClasses = value.trim()
    }

    fun getStateClasses(): List<String> = toList(state.stateClasses)

    fun getStyleFileNamesText(): String = state.styleFileNames

    fun setStyleFileNamesText(value: String) {
        state.styleFileNames = value.trim()
    }

    fun getStyleFileNames(): List<String> = toList(state.styleFileNames)

    private fun toList(value: String): List<String> {
        return value.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
