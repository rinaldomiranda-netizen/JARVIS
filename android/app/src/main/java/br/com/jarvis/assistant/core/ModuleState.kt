package br.com.jarvis.assistant.core

/** Estados apresentados na interface para cada módulo do JARVIS. */
enum class ModuleState(val label: String) {
    AVAILABLE("DISPONÍVEL"),
    ACTIVE("ATIVO"),
    BLOCKED("BLOQUEADO"),
    WAITING_PERMISSION("AGUARDANDO PERMISSÃO"),
    RUNNING("EXECUTANDO"),
    ERROR("ERRO")
}

/** Estado da sessão de controle, sempre iniciada e encerrada pelo proprietário do aparelho. */
enum class SessionState(val label: String) {
    INACTIVE("SESSÃO ENCERRADA"),
    ACTIVE("SESSÃO ATIVA"),
    PAUSED("SESSÃO PAUSADA");

    val allowsActions: Boolean get() = this == ACTIVE
}
