package com.example.typespec.endpoints

import com.example.typespec.TypeSpecFileType
import com.example.typespec.TypeSpecRouteParser
import com.intellij.microservices.endpoints.EndpointType
import com.intellij.microservices.endpoints.EndpointsFilter
import com.intellij.microservices.endpoints.EndpointsProvider
import com.intellij.microservices.endpoints.FrameworkPresentation
import com.intellij.navigation.ItemPresentation
import com.intellij.openapi.application.ReadAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.ModificationTracker
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.psi.PsiDocumentManager
import com.intellij.psi.PsiElement
import com.intellij.psi.PsiManager
import com.intellij.psi.search.FileTypeIndex
import com.intellij.psi.search.GlobalSearchScope
import javax.swing.Icon

data class TypeSpecEndpointGroup(
    val project: Project,
    val file: VirtualFile,
)

data class TypeSpecEndpoint(
    val method: String,
    val path: String,
    val operationName: String,
    val line: Int,
)

/**
 * Contributes TypeSpec HTTP operations (`@typespec/http` verb decorators under `@route` scopes)
 * to the IDE Endpoints tool window. Routes are derived with the heuristic [TypeSpecRouteParser]
 * because `.tsp` files carry no PSI structure; see the parser for limitations.
 */
class TypeSpecEndpointsProvider : EndpointsProvider<TypeSpecEndpointGroup, TypeSpecEndpoint> {
    // `EndpointTypes.HTTP_SERVER_TYPE` is not visible outside the platform, so an equivalent
    // endpoint type is constructed directly with the same query tag.
    override val endpointType: EndpointType = EndpointType(
        "http-server",
        TypeSpecFileType.icon,
    ) { "HTTP Server" }

    override val presentation: FrameworkPresentation = FrameworkPresentation(
        "TypeSpec",
        "TypeSpec",
        TypeSpecFileType.icon,
    )

    override fun getStatus(project: Project): EndpointsProvider.Status {
        val hasTypeSpecFiles = ReadAction.compute<Boolean, RuntimeException> {
            FileTypeIndex.getFiles(TypeSpecFileType, GlobalSearchScope.projectScope(project)).isNotEmpty()
        }
        return if (hasTypeSpecFiles) EndpointsProvider.Status.HAS_ENDPOINTS else EndpointsProvider.Status.UNAVAILABLE
    }

    override fun getEndpointGroups(project: Project, filter: EndpointsFilter): Iterable<TypeSpecEndpointGroup> =
        ReadAction.compute<List<TypeSpecEndpointGroup>, RuntimeException> {
            FileTypeIndex.getFiles(TypeSpecFileType, GlobalSearchScope.projectScope(project))
                .filter { parseEndpoints(it).isNotEmpty() }
                .map { TypeSpecEndpointGroup(project, it) }
        }

    override fun getEndpoints(group: TypeSpecEndpointGroup): Iterable<TypeSpecEndpoint> =
        parseEndpoints(group.file)

    override fun isValidEndpoint(group: TypeSpecEndpointGroup, endpoint: TypeSpecEndpoint): Boolean {
        if (!group.file.isValid) {
            return false
        }
        return parseEndpoints(group.file).any {
            it.method == endpoint.method && it.path == endpoint.path && it.operationName == endpoint.operationName
        }
    }

    override fun getEndpointPresentation(group: TypeSpecEndpointGroup, endpoint: TypeSpecEndpoint): ItemPresentation =
        object : ItemPresentation {
            override fun getPresentableText(): String = "${endpoint.method} ${endpoint.path}"
            override fun getLocationString(): String = "${group.file.name}:${endpoint.line + 1}"
            override fun getIcon(unused: Boolean): Icon = TypeSpecFileType.icon
        }

    override fun getNavigationElement(group: TypeSpecEndpointGroup, endpoint: TypeSpecEndpoint): PsiElement? {
        val psiFile = PsiManager.getInstance(group.project).findFile(group.file) ?: return null
        val document = PsiDocumentManager.getInstance(group.project).getDocument(psiFile) ?: return psiFile
        if (endpoint.line >= document.lineCount) {
            return psiFile
        }
        val offset = document.getLineStartOffset(endpoint.line)
        return psiFile.findElementAt(offset) ?: psiFile
    }

    override fun getModificationTracker(project: Project): ModificationTracker =
        PsiManager.getInstance(project).modificationTracker

    private fun parseEndpoints(file: VirtualFile): List<TypeSpecEndpoint> {
        val text = try {
            String(file.contentsToByteArray(), file.charset)
        } catch (e: Exception) {
            return emptyList()
        }
        return TypeSpecRouteParser.parse(text).map {
            TypeSpecEndpoint(
                method = it.method,
                path = it.path,
                operationName = it.operationName,
                line = it.line,
            )
        }
    }
}
