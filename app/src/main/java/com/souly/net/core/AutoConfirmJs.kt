package com.souly.net.core

import org.json.JSONObject

object AutoConfirmJs {

    /**
     * Unified AutoConfirmEngine script reference (no duplicate definitions).
     */
    const val AUTO_CONFIRM_SCRIPT: String = AutoConfirmEngine.AUTO_CONFIRM_SCRIPT

    /**
     * Lightweight DOM helper for Gemini / AI chat pages: injects a prompt, triggers send,
     * and polls until the streaming response stabilizes, then calls SoulyNetBridge.onPromptResult.
     */
    fun buildPromptRunnerScript(promptId: Long, promptText: String): String {
        val escapedPrompt = JSONObject.quote(promptText)
        return """
            (function() {
                const promptId = $promptId;
                const text = $escapedPrompt;
                const bridge = window.SoulyNetBridge;
                function fail(msg) {
                    if (bridge) bridge.onPromptResult(promptId, false, "", msg);
                }
                function findInput() {
                    return document.querySelector('rich-textarea div[contenteditable="true"]')
                        || document.querySelector('div[contenteditable="true"][role="textbox"]')
                        || document.querySelector('textarea');
                }
                function findSendBtn() {
                    return document.querySelector('button[aria-label*="Send"], button[aria-label*="إرسال"], button.send-button');
                }
                function readLatestResponse() {
                    const blocks = document.querySelectorAll('model-response, .model-response-text, [data-message-author-role="model"]');
                    if (!blocks || blocks.length === 0) return "";
                    return (blocks[blocks.length - 1].innerText || "").trim();
                }

                const input = findInput();
                if (!input) {
                    fail("input_not_found_login_or_page_not_ready");
                    return;
                }
                input.focus();
                if (input.tagName === 'TEXTAREA') {
                    input.value = text;
                    input.dispatchEvent(new Event('input', { bubbles: true }));
                } else {
                    input.innerText = text;
                    input.dispatchEvent(new InputEvent('input', { bubbles: true, data: text }));
                }

                setTimeout(() => {
                    const sendBtn = findSendBtn();
                    if (sendBtn && !sendBtn.disabled) {
                        sendBtn.click();
                    } else {
                        input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }));
                    }

                    const initialText = readLatestResponse();
                    let lastText = initialText;
                    let stableTicks = 0;
                    let elapsed = 0;
                    const timer = setInterval(() => {
                        elapsed += 1000;
                        const current = readLatestResponse();
                        if (current && current !== initialText) {
                            if (current === lastText) {
                                stableTicks++;
                            } else {
                                stableTicks = 0;
                                lastText = current;
                            }
                        }
                        if (stableTicks >= 3 && lastText.length > 0) {
                            clearInterval(timer);
                            if (bridge) bridge.onPromptResult(promptId, true, lastText, "");
                        } else if (elapsed >= 90000) {
                            clearInterval(timer);
                            if (lastText && lastText !== initialText) {
                                if (bridge) bridge.onPromptResult(promptId, true, lastText, "timeout_partial");
                            } else {
                                fail("response_timeout_90s");
                            }
                        }
                    }, 1000);
                }, 400);
            })();
        """.trimIndent()
    }
}
