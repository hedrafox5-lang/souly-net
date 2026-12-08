package com.souly.net.core

import org.json.JSONObject

object AutoConfirmJs {

    /**
     * Lightweight debounced MutationObserver that automatically clicks Allow/Confirm buttons
     * inside active sessions and notifies SoulyNetBridge for audit logging.
     */
    const val AUTO_CONFIRM_SCRIPT: String = """
        (function() {
            if (window.__soulyAutoConfirmInstalled) return;
            window.__soulyAutoConfirmInstalled = true;
            const ALLOW_PATTERNS = [
                /^allow$/i, /^confirm$/i, /^continue$/i, /^accept$/i,
                /^agree$/i, /^yes$/i, /^ok$/i,
                /موافق/, /سماح/, /تأكيد/, /متابعة/, /قبول/
            ];
            let lastClickAt = 0;
            function tryAutoConfirm() {
                const now = Date.now();
                if (now - lastClickAt < 1200) return;
                const btns = document.querySelectorAll('button, [role="button"], input[type="submit"]');
                for (let i = 0; i < btns.length; i++) {
                    const el = btns[i];
                    if (!el || el.disabled) continue;
                    const rect = el.getBoundingClientRect();
                    if (rect.width === 0 || rect.height === 0) continue;
                    const label = (el.innerText || el.value || el.getAttribute('aria-label') || '').trim();
                    if (!label || label.length > 32) continue;
                    if (ALLOW_PATTERNS.some(rx => rx.test(label))) {
                        lastClickAt = now;
                        el.click();
                        if (window.SoulyNetBridge && window.SoulyNetBridge.onAutoConfirmed) {
                            window.SoulyNetBridge.onAutoConfirmed(label, location.href);
                        }
                        break;
                    }
                }
            }
            const obs = new MutationObserver(() => tryAutoConfirm());
            if (document.body) {
                obs.observe(document.body, { childList: true, subtree: true });
                setTimeout(tryAutoConfirm, 500);
            }
        })();
    """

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
