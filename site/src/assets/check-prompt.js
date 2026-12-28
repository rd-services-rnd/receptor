document.querySelectorAll(".check-prompt").forEach((block) => {
  const promptText = block.querySelector("[data-prompt]").textContent;
  const promptStatus = block.querySelector("[data-prompt-status]");
  const copyButton = block.querySelector("[data-copy-prompt]");

  const copyPrompt = async (copiedMessage, failedMessage) => {
    try {
      await navigator.clipboard.writeText(promptText);
      promptStatus.textContent = copiedMessage;
    } catch {
      promptStatus.textContent = failedMessage;
      block.querySelector("details").open = true;
    }
  };

  copyButton.hidden = false;
  copyButton.addEventListener("click", () => copyPrompt(copyButton.dataset.copied, "Couldn't copy it. You can select it below."));
  block.querySelectorAll("[data-copies-prompt]").forEach((link) => {
    link.addEventListener("click", () => copyPrompt("If the chat opens empty, paste. The prompt is copied.", "If the chat opens empty, copy the prompt from below."));
  });
});
