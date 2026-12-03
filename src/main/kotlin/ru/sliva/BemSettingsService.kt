package ru.sliva

import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.project.Project

@Service(Service.Level.PROJECT)
class BemSettingsService(private val project: Project) {

    data class Rules(
        val elementSeparator: String,
        val modifierSeparator: String,
        val javaScriptPrefixes: List<String>,
        val utilityPrefixes: List<String>,
        val libraryPrefixes: List<String>
    ) {
        fun signature(): String = listOf(
            elementSeparator,
            modifierSeparator,
            javaScriptPrefixes.joinToString(","),
            utilityPrefixes.joinToString(","),
            libraryPrefixes.joinToString(",")
        ).joinToString("|")
    }

    fun dictionary(): List<String> {
        return project.service<BemSettingsState>().getDictionaryList()
    }

    fun ignoredTags(): Set<String> {
        return project.service<BemSettingsState>().getIgnoredTags()
    }

    fun ignoredClasses(): Set<String> {
        return project.service<BemSettingsState>().getIgnoredClasses()
    }

    fun emmetPrefix(utilityClass: String?): String? {
        if (utilityClass.isNullOrBlank()) {
            return null
        }

        val prefixes = project.service<BemSettingsState>().getEmmetPrefixes()
        return utilityClass
            .split(".")
            .filter { it.isNotBlank() }
            .firstNotNullOfOrNull { prefixes["." + it.removePrefix(".")] }
    }

    fun emmetPrefixes(): Map<String, String> {
        return project.service<BemSettingsState>().getEmmetPrefixes()
    }

    fun stateClasses(): List<String> {
        return project.service<BemSettingsState>().getStateClasses()
    }

    fun styleFileNames(): List<String> {
        return project.service<BemSettingsState>().getStyleFileNames()
    }

    fun rules(): Rules {
        val state = project.service<BemSettingsState>()
        return Rules(
            elementSeparator = state.getElementSeparator(),
            modifierSeparator = state.getModifierSeparator(),
            javaScriptPrefixes = state.getJavaScriptPrefixes(),
            utilityPrefixes = state.getUtilityPrefixes(),
            libraryPrefixes = state.getLibraryPrefixes()
        )
    }
}
