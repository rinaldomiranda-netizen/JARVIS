package br.com.jarvis.assistant.core

/** Visão mínima de um nó de acessibilidade, permitindo testar a leitura sem Android. */
interface ScreenNode {
    val text: String?
    val contentDescription: String?
    val hintText: String?
    val className: String?
    val isVisible: Boolean
    val isPassword: Boolean
    val isEditable: Boolean
    val isClickable: Boolean
    val isCheckable: Boolean
    val isChecked: Boolean
    val isHeading: Boolean
    val isScrollable: Boolean
    val centerX: Int
    val centerY: Int
    val childCount: Int
    fun child(index: Int): ScreenNode?
}

enum class ElementRole(val label: String) {
    TITLE("Título"),
    BUTTON("Botão"),
    FIELD("Campo"),
    PASSWORD_FIELD("Campo de senha"),
    OPTION("Opção"),
    MENU("Menu"),
    IMAGE("Imagem descrita"),
    LIST("Lista"),
    TEXT("Texto")
}

data class ScreenElement(
    val role: ElementRole,
    val label: String,
    val clickable: Boolean,
    val centerX: Int,
    val centerY: Int,
    val node: ScreenNode? = null
)

data class ScreenReading(
    val elements: List<ScreenElement>,
    val unlabeledVisuals: Int,
    val protectedFields: Int,
    val truncated: Boolean
) {
    val isEmpty: Boolean get() = elements.isEmpty()

    fun summary(): String {
        if (elements.isEmpty()) {
            return if (unlabeledVisuals > 0)
                "Não encontrei texto acessível. Há $unlabeledVisuals elementos visuais sem descrição que não consigo identificar."
            else "Nenhum texto acessível foi encontrado. O aplicativo pode bloquear a leitura."
        }
        val counts = elements.groupingBy { it.role }.eachCount()
        val parts = ElementRole.values().mapNotNull { role -> counts[role]?.let { "$it ${role.label.lowercase()}" } }
        val notes = mutableListOf<String>()
        if (protectedFields > 0) notes += "$protectedFields campo(s) editável(is) ou de senha tiveram o conteúdo ignorado"
        if (unlabeledVisuals > 0) notes += "$unlabeledVisuals elemento(s) visual(is) sem descrição não foram identificados"
        if (truncated) notes += "leitura limitada para proteger desempenho"
        return "Identifiquei " + parts.joinToString(", ") + "." + if (notes.isEmpty()) "" else " " + notes.joinToString("; ") + "."
    }

    fun asText(maxChars: Int = 3000): String = elements.joinToString("\n") { "${it.role.label}: ${it.label}" }.take(maxChars)
}

/**
 * Converte a árvore de acessibilidade em elementos legíveis. Campos editáveis e de senha
 * nunca têm o conteúdo lido: apenas o rótulo/dica é usado, e seus descendentes são ignorados.
 */
object ScreenTreeReader {
    fun read(root: ScreenNode?, maxNodes: Int = 400, maxDepth: Int = 30, maxElements: Int = 160): ScreenReading {
        val elements = mutableListOf<ScreenElement>()
        val seen = HashSet<String>()
        var visited = 0
        var unlabeled = 0
        var protectedFields = 0
        var truncated = false

        fun add(element: ScreenElement) {
            if (elements.size >= maxElements) { truncated = true; return }
            val key = element.role.name + "|" + element.label
            if (seen.add(key)) elements += element
        }

        fun visit(node: ScreenNode?, depth: Int, clickableAncestor: Boolean) {
            if (node == null) return
            if (visited >= maxNodes || depth > maxDepth) { truncated = true; return }
            if (!node.isVisible) return
            visited++

            val cls = node.className.orEmpty()
            val text = node.text?.trim().orEmpty()
            val desc = node.contentDescription?.trim().orEmpty()
            val hint = node.hintText?.trim().orEmpty()

            if (node.isPassword) {
                protectedFields++
                add(ScreenElement(ElementRole.PASSWORD_FIELD, (hint.ifBlank { desc }).ifBlank { "sem rótulo" }, true, node.centerX, node.centerY, node))
                return
            }
            if (node.isEditable) {
                protectedFields++
                add(ScreenElement(ElementRole.FIELD, (hint.ifBlank { desc }).ifBlank { "sem rótulo" }, true, node.centerX, node.centerY, node))
                return
            }

            val label = text.ifBlank { desc }
            val clickable = node.isClickable || clickableAncestor
            val role = when {
                node.isHeading -> ElementRole.TITLE
                node.isCheckable || cls.endsWith("CheckBox") || cls.endsWith("Switch") || cls.endsWith("RadioButton") -> ElementRole.OPTION
                cls.contains("Menu", ignoreCase = true) -> ElementRole.MENU
                cls.endsWith("Button") || cls.endsWith("ImageButton") || (node.isClickable && label.isNotBlank()) -> ElementRole.BUTTON
                cls.endsWith("ImageView") || cls.endsWith("Image") -> ElementRole.IMAGE
                else -> ElementRole.TEXT
            }
            if (label.isNotBlank()) {
                val shown = if (role == ElementRole.OPTION) label + if (node.isChecked) " (marcado)" else " (desmarcado)" else label
                add(ScreenElement(role, shown.take(200), clickable, node.centerX, node.centerY, node))
            } else if ((cls.endsWith("ImageView") || cls.endsWith("ImageButton")) && node.childCount == 0) {
                unlabeled++
            }

            for (i in 0 until node.childCount) {
                if (visited >= maxNodes) { truncated = true; break }
                visit(node.child(i), depth + 1, clickable && label.isBlank())
            }
        }

        visit(root, 0, false)
        return ScreenReading(elements, unlabeled, protectedFields, truncated)
    }

    /** Procura o elemento cujo rótulo corresponde ao texto pedido pelo usuário. */
    fun findByLabel(reading: ScreenReading, query: String): ScreenElement? {
        val q = TextNormalizer.normalize(query)
        if (q.isBlank()) return null
        val usable = reading.elements.filter { it.role != ElementRole.PASSWORD_FIELD }
        fun norm(e: ScreenElement) = TextNormalizer.normalize(e.label.removeSuffix(" (marcado)").removeSuffix(" (desmarcado)"))
        return usable.firstOrNull { norm(it) == q && it.clickable }
            ?: usable.firstOrNull { norm(it) == q }
            ?: usable.firstOrNull { norm(it).startsWith(q) && it.clickable }
            ?: usable.firstOrNull { q.length >= 3 && norm(it).contains(q) && it.clickable }
            ?: usable.firstOrNull { q.length >= 3 && norm(it).contains(q) }
    }
}
