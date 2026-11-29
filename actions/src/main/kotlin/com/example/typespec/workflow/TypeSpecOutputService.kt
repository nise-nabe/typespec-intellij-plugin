package com.example.typespec.workflow

import com.example.typespec.TypeSpecBundle
import com.intellij.execution.filters.Filter
import com.intellij.execution.filters.OpenFileHyperlinkInfo
import com.intellij.execution.ui.ConsoleView
import com.intellij.execution.ui.ConsoleViewContentType
import com.intellij.execution.filters.TextConsoleBuilderFactory
import com.intellij.openapi.Disposable
import com.intellij.openapi.components.Service
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.components.JBTabbedPane
import java.nio.file.Paths
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.swing.JComponent
import javax.swing.SwingUtilities

private class TypeSpecDiagnosticConsoleFilter(
    private val project: Project,
) : Filter {
    override fun applyFilter(line: String, entireLength: Int): Filter.Result? {
        val workingDirectory = project.basePath?.let { Paths.get(it) }
        val link = TypeSpecDiagnosticLinkParser.parse(line, workingDirectory) ?: return null
        val virtualFile = LocalFileSystem.getInstance().findFileByPath(link.path.toString())
            ?: findByRelativeSuffix(link)
            ?: return null
        // tsp prints 1-based lines and 0-based columns; clamp defensively.
        val hyperlinkInfo = OpenFileHyperlinkInfo(
            project,
            virtualFile,
            (link.line - 1).coerceAtLeast(0),
            link.column.coerceAtLeast(0),
        )
        return Filter.Result(
            entireLength - line.length + link.startOffset,
            entireLength - line.length + link.endOffset,
            hyperlinkInfo,
        )
    }

    // tsp prints paths relative to the compile working directory, which is the TypeSpec project
    // root and can be a nested directory inside the IDE project (monorepos). When the direct
    // resolution misses, fall back to the indexed file whose path ends with the relative path.
    private fun findByRelativeSuffix(link: TypeSpecDiagnosticLink) =
        com.intellij.openapi.application.ReadAction.compute<com.intellij.openapi.vfs.VirtualFile?, RuntimeException> {
            val suffix = link.rawPath.replace('\\', '/').trimStart('/')
            val fileName = suffix.substringAfterLast('/')
            com.intellij.psi.search.FilenameIndex.getVirtualFilesByName(
                fileName,
                com.intellij.psi.search.GlobalSearchScope.projectScope(project),
            ).firstOrNull { it.path.endsWith(suffix) }
        }
}

@Service(Service.Level.PROJECT)
class TypeSpecOutputService(project: Project) : Disposable {
    private val generalConsole = createConsole(project)
    private val traceConsole = createConsole(project)
    private val tabbedPane = JBTabbedPane().apply {
        addTab(TypeSpecBundle.message("toolWindow.typespecOutput.tab.general"), generalConsole.component)
        addTab(TypeSpecBundle.message("toolWindow.typespecOutput.tab.trace"), traceConsole.component)
    }

    init {
        Disposer.register(this, generalConsole)
        Disposer.register(this, traceConsole)
    }

    fun append(line: String) {
        appendTo(generalConsole, line)
    }

    fun appendTrace(line: String) {
        appendTo(traceConsole, line)
    }

    fun clear() {
        SwingUtilities.invokeLater {
            generalConsole.clear()
            traceConsole.clear()
        }
    }

    fun consoleComponent(): JComponent = tabbedPane

    fun show(project: Project) {
        val toolWindow = ToolWindowManager.getInstance(project).getToolWindow(TOOL_WINDOW_ID) ?: return
        toolWindow.activate(null)
    }

    override fun dispose() {
    }

    private fun appendTo(console: ConsoleView, line: String) {
        val timestamp = LocalTime.now().format(TIMESTAMP_FORMAT)
        val entry = "[$timestamp] $line\n"
        SwingUtilities.invokeLater {
            console.print(entry, ConsoleViewContentType.NORMAL_OUTPUT)
            console.requestScrollingToEnd()
        }
    }

    private fun createConsole(project: Project): ConsoleView {
        val builder = TextConsoleBuilderFactory.getInstance().createBuilder(project)
        builder.addFilter(TypeSpecDiagnosticConsoleFilter(project))
        return builder.console
    }

    companion object {
        const val TOOL_WINDOW_ID = "TypeSpec Output"
        private val TIMESTAMP_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

        fun getInstance(project: Project): TypeSpecOutputService =
            project.getService(TypeSpecOutputService::class.java)
    }
}
