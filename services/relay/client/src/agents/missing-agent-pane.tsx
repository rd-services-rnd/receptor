import { Pane } from "../controls/pane.tsx";

export function MissingAgentPane({ onClose }: { onClose: () => void }) {
  return (
    <Pane title="Agent not found" backText="All agents" onClose={onClose}>
      <div class="pane-sec"><p>No agent with this address is connected to your account. It may have been disconnected.</p></div>
    </Pane>
  );
}
