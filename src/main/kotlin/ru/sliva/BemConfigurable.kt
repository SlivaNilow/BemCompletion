package ru.sliva

import com.intellij.openapi.components.service
import com.intellij.openapi.options.Configurable
import com.intellij.openapi.project.Project
import javax.swing.*
import java.awt.BorderLayout
import java.awt.Dimension

class BemConfigurable(private val project: Project) : Configurable {

    private val dictionaryArea = JTextArea()
    private val ignoredTagsArea = JTextArea()
    private val ignoredClassesArea = JTextArea()
    private val emmetPrefixesArea = JTextArea()
    private val sourcePathField = JTextField()
    private val templateFileNamesArea = JTextArea()
    private val learningFileField = JTextField()
    private val excludedPathsArea = JTextArea()
    private val elementSeparatorField = JTextField()
    private val modifierSeparatorField = JTextField()
    private val javaScriptPrefixesArea = JTextArea()
    private val utilityPrefixesArea = JTextArea()
    private val libraryPrefixesArea = JTextArea()
    private val ignoredLearnedPatternsArea = JTextArea()
    private val styleFileNamesArea = JTextArea()
    private val stateClassesArea = JTextArea()
    private val autoPopupCheckBox = JCheckBox("Открывать подсказку сразу после вставки элемента")
    private val statisticsArea = JTextArea().apply {
        isEditable = false
    }

    override fun createComponent(): JComponent {
        reset()

        return JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            add(createTextField("Source directory (relative to project)", sourcePathField))
            add(createField("Template file names (one name per line)", templateFileNamesArea, 70))
            add(createTextField("Portable learning file", learningFileField))
            add(createField("Excluded source paths (one per line)", excludedPathsArea, 60))
            add(createTextField("BEM element separator", elementSeparatorField))
            add(createTextField("BEM modifier separator", modifierSeparatorField))
            add(createField("JavaScript class prefixes", javaScriptPrefixesArea, 50))
            add(createField("Utility class prefixes", utilityPrefixesArea, 50))
            add(createField("Library class prefixes", libraryPrefixesArea, 60))
            add(createField("Ignored learned rows (one per line)", ignoredLearnedPatternsArea, 60))
            add(createField("BEM dictionary", dictionaryArea, 180))
            add(createField("Ignored HTML tags", ignoredTagsArea, 70))
            add(createField("Ignored CSS classes", ignoredClassesArea, 70))
            add(createField("Emmet prefixes", emmetPrefixesArea, 90))
            add(createField("Style file names (one name per line)", styleFileNamesArea, 50))
            add(createField("State classes", stateClassesArea, 90))
            add(autoPopupCheckBox)
            add(createLearningActions())
            add(createField("Learning statistics", statisticsArea, 180))
        }
    }

    override fun isModified(): Boolean {
        val settings = project.service<BemSettingsState>()
        return dictionaryArea.text != settings.getDictionaryText()
                || ignoredTagsArea.text != settings.getIgnoredTagsText()
                || ignoredClassesArea.text != settings.getIgnoredClassesText()
                || emmetPrefixesArea.text != settings.getEmmetPrefixesText()
                || sourcePathField.text != settings.getSourcePath()
                || templateFileNamesArea.text != settings.getTemplateFileNamesText()
                || learningFileField.text != settings.getLearningFile()
                || excludedPathsArea.text != settings.getExcludedPathsText()
                || elementSeparatorField.text != settings.getElementSeparator()
                || modifierSeparatorField.text != settings.getModifierSeparator()
                || javaScriptPrefixesArea.text != settings.getJavaScriptPrefixesText()
                || utilityPrefixesArea.text != settings.getUtilityPrefixesText()
                || libraryPrefixesArea.text != settings.getLibraryPrefixesText()
                || ignoredLearnedPatternsArea.text != settings.getIgnoredLearnedPatternsText()
                || styleFileNamesArea.text != settings.getStyleFileNamesText()
                || stateClassesArea.text != settings.getStateClassesText()
                || autoPopupCheckBox.isSelected != settings.isAutoPopupAfterInsert()
    }

    override fun apply() {
        val settings = project.service<BemSettingsState>()
        settings.setDictionaryText(dictionaryArea.text)
        settings.setIgnoredTagsText(ignoredTagsArea.text)
        settings.setIgnoredClassesText(ignoredClassesArea.text)
        settings.setEmmetPrefixesText(emmetPrefixesArea.text)
        settings.setSourcePath(sourcePathField.text)
        settings.setTemplateFileNamesText(templateFileNamesArea.text)
        settings.setLearningFile(learningFileField.text)
        settings.setExcludedPathsText(excludedPathsArea.text)
        settings.setElementSeparator(elementSeparatorField.text)
        settings.setModifierSeparator(modifierSeparatorField.text)
        settings.setJavaScriptPrefixesText(javaScriptPrefixesArea.text)
        settings.setUtilityPrefixesText(utilityPrefixesArea.text)
        settings.setLibraryPrefixesText(libraryPrefixesArea.text)
        settings.setIgnoredLearnedPatternsText(ignoredLearnedPatternsArea.text)
        settings.setStyleFileNamesText(styleFileNamesArea.text)
        settings.setStateClassesText(stateClassesArea.text)
        settings.setAutoPopupAfterInsert(autoPopupCheckBox.isSelected)
        project.service<BemLearningService>().scheduleRescan()
    }

    override fun reset() {
        val settings = project.service<BemSettingsState>()
        dictionaryArea.text = settings.getDictionaryText()
        ignoredTagsArea.text = settings.getIgnoredTagsText()
        ignoredClassesArea.text = settings.getIgnoredClassesText()
        emmetPrefixesArea.text = settings.getEmmetPrefixesText()
        sourcePathField.text = settings.getSourcePath()
        templateFileNamesArea.text = settings.getTemplateFileNamesText()
        learningFileField.text = settings.getLearningFile()
        excludedPathsArea.text = settings.getExcludedPathsText()
        elementSeparatorField.text = settings.getElementSeparator()
        modifierSeparatorField.text = settings.getModifierSeparator()
        javaScriptPrefixesArea.text = settings.getJavaScriptPrefixesText()
        utilityPrefixesArea.text = settings.getUtilityPrefixesText()
        libraryPrefixesArea.text = settings.getLibraryPrefixesText()
        ignoredLearnedPatternsArea.text = settings.getIgnoredLearnedPatternsText()
        styleFileNamesArea.text = settings.getStyleFileNamesText()
        stateClassesArea.text = settings.getStateClassesText()
        autoPopupCheckBox.isSelected = settings.isAutoPopupAfterInsert()
        refreshStatistics()
    }

    override fun getDisplayName(): String = "BEM Helper"

    private fun createField(title: String, area: JTextArea, height: Int): JComponent {
        return JPanel(BorderLayout()).apply {
            border = BorderFactory.createTitledBorder(title)
            val scrollPane = JScrollPane(area)
            scrollPane.preferredSize = Dimension(0, height)
            add(scrollPane, BorderLayout.CENTER)
        }
    }

    private fun createTextField(title: String, field: JTextField): JComponent {
        return JPanel(BorderLayout()).apply {
            border = BorderFactory.createTitledBorder(title)
            add(field, BorderLayout.CENTER)
        }
    }

    private fun createLearningActions(): JComponent {
        return JPanel().apply {
            layout = BoxLayout(this, BoxLayout.X_AXIS)
            add(JButton("Rebuild learning database").apply {
                addActionListener {
                    project.service<BemLearningService>().scheduleRescan()
                    refreshStatistics()
                }
            })
            add(Box.createHorizontalStrut(8))
            add(JButton("Clear current project profile").apply {
                addActionListener {
                    project.service<BemLearningService>().clearCurrentProfile()
                    refreshStatistics()
                }
            })
            add(Box.createHorizontalStrut(8))
            add(JButton("Refresh statistics").apply {
                addActionListener { refreshStatistics() }
            })
        }
    }

    private fun refreshStatistics() {
        statisticsArea.text = project.service<BemLearningService>().statisticsText()
        statisticsArea.caretPosition = 0
    }
}
