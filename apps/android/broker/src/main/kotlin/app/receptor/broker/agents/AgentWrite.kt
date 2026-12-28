package app.receptor.broker.agents

class AgentWrite(val saveIfUnchanged: () -> Boolean, val onSaved: () -> Unit)
