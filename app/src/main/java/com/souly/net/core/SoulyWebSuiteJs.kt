package com.souly.net.core

import org.json.JSONObject

object SoulyWebSuiteJs {

    fun buildInitScript(
        hideNativeInput: Boolean,
        trimTurboEnabled: Boolean,
        trimKeepCount: Int
    ): String {
        val hideFlag = if (hideNativeInput) "true" else "false"
        val turboFlag = if (trimTurboEnabled) "true" else "false"
        val keep = trimKeepCount.coerceIn(4, 60)
        return """
            (function() {
                try {
                    var host = (location && location.hostname) ? location.hostname.toLowerCase() : '';
                    var isGemini = host.indexOf('gemini.google.com') !== -1 || host.indexOf('bard.google.com') !== -1;
                    if (!isGemini) return 'SKIP_NON_GEMINI';

                    window.__soulyHideNativeInput = $hideFlag;
                    window.__soulyTrimTurbo = $turboFlag;
                    window.__soulyTrimKeepCount = $keep;

                    if (document.documentElement) {
                        if (window.__soulyHideNativeInput) {
                            document.documentElement.classList.add('sv5-hide-native');
                        } else {
                            document.documentElement.classList.remove('sv5-hide-native');
                        }
                    }

                    if (!document.getElementById('souly-sv5-style')) {
                        var style = document.createElement('style');
                        style.id = 'souly-sv5-style';
                        style.textContent = [
                            '*, *::before, *::after {',
                            '  animation-duration: 0.01ms !important;',
                            '  animation-iteration-count: 1 !important;',
                            '  transition-duration: 0.01ms !important;',
                            '  scroll-behavior: auto !important;',
                            '  backdrop-filter: none !important;',
                            '  -webkit-backdrop-filter: none !important;',
                            '}',
                            'html.sv5-hide-native .input-area-container,',
                            'html.sv5-hide-native input-container,',
                            'html.sv5-hide-native .input-area,',
                            'html.sv5-hide-native chat-window-content .bottom-container {',
                            '  position: fixed !important;',
                            '  left: -9999px !important;',
                            '  bottom: 0 !important;',
                            '  width: 1px !important;',
                            '  height: 1px !important;',
                            '  opacity: 0.01 !important;',
                            '  pointer-events: none !important;',
                            '  overflow: hidden !important;',
                            '}',
                            '.sv5-trimmed-turn {',
                            '  display: none !important;',
                            '}',
                            'user-query, model-response, .conversation-container, .response-container, .query-content, .model-response-text {',
                            '  max-width: 100% !important;',
                            '  width: 100% !important;',
                            '  margin-left: 0 !important;',
                            '  margin-right: 0 !important;',
                            '  box-sizing: border-box !important;',
                            '}',
                            '.user-query-bubble-with-background, .query-text {',
                            '  max-width: 100% !important;',
                            '  width: 100% !important;',
                            '  box-sizing: border-box !important;',
                            '}',
                            'p, li, h1, h2, h3, h4, blockquote, .markdown, .query-text, .model-response-text {',
                            '  unicode-bidi: plaintext !important;',
                            '  text-align: start !important;',
                            '}',
                            'pre, code, .code-container {',
                            '  direction: ltr !important;',
                            '  text-align: left !important;',
                            '  unicode-bidi: isolate !important;',
                            '}',
                            '.souly-code-bar {',
                            '  display: flex;',
                            '  align-items: center;',
                            '  justify-content: space-between;',
                            '  background: #0b1324;',
                            '  color: #38bdf8;',
                            '  border: 1px solid #1e293b;',
                            '  border-inline-start: 3px solid #00f0ff;',
                            '  border-bottom: none;',
                            '  border-radius: 6px 6px 0 0;',
                            '  padding: 4px 8px;',
                            '  font-size: 11px;',
                            '  font-family: sans-serif;',
                            '  direction: rtl;',
                            '}',
                            '.souly-code-bar[data-lang="KOTLIN"], .souly-code-bar[data-lang="JAVA"] { border-inline-start-color: #a855f7; color: #c084fc; }',
                            '.souly-code-bar[data-lang="PHP"], .souly-code-bar[data-lang="SQL"] { border-inline-start-color: #f59e0b; color: #fbbf24; }',
                            '.souly-code-bar[data-lang="BASH"], .souly-code-bar[data-lang="SHELL"], .souly-code-bar[data-lang="JSON"] { border-inline-start-color: #10b981; color: #34d399; }',
                            '.souly-code-bar-btns { display: flex; gap: 6px; }',
                            '.souly-code-btn, .sv5-bubble-btn {',
                            '  background: #162038;',
                            '  color: #e2e8f0;',
                            '  border: 1px solid #334155;',
                            '  border-radius: 4px;',
                            '  padding: 2px 8px;',
                            '  font-size: 10px;',
                            '  cursor: pointer;',
                            '}',
                            '.souly-code-collapsed {',
                            '  max-height: 54px !important;',
                            '  overflow: hidden !important;',
                            '  opacity: 0.72;',
                            '}',
                            '.sv5-bubble-bar {',
                            '  display: flex;',
                            '  gap: 6px;',
                            '  justify-content: flex-end;',
                            '  margin: 4px 0 6px 0;',
                            '  direction: rtl;',
                            '}'
                        ].join('\n');
                        (document.head || document.documentElement).appendChild(style);
                    }

                    window.__soulySetHideNativeInput = function(hide) {
                        window.__soulyHideNativeInput = !!hide;
                        if (document.documentElement) {
                            if (hide) document.documentElement.classList.add('sv5-hide-native');
                            else document.documentElement.classList.remove('sv5-hide-native');
                        }
                        return hide ? 'HIDDEN' : 'VISIBLE';
                    };

                    window.__soulySetTrimMode = function(turboEnabled, keepArg) {
                        window.__soulyTrimTurbo = !!turboEnabled;
                        if (keepArg) window.__soulyTrimKeepCount = Number(keepArg);
                        return window.__soulyTrimDom(window.__soulyTrimKeepCount);
                    };

                    window.__soulyTrimDom = function(keepArg) {
                        var keep = Number(keepArg || window.__soulyTrimKeepCount || 14);
                        if (isNaN(keep) || keep < 4) keep = 14;
                        var turns = document.querySelectorAll('.conversation-container, user-query, model-response');
                        var hidden = 0;
                        for (var i = 0; i < turns.length; i++) {
                            var shouldHide = window.__soulyTrimTurbo && (i < turns.length - keep);
                            if (shouldHide) {
                                turns[i].classList.add('sv5-trimmed-turn');
                                hidden++;
                            } else {
                                turns[i].classList.remove('sv5-trimmed-turn');
                            }
                        }
                        return hidden;
                    };

                    function copyTextSafe(txt) {
                        if (!txt) return false;
                        try {
                            if (window.SoulyNetBridge && typeof window.SoulyNetBridge.copyToClipboard === 'function') {
                                window.SoulyNetBridge.copyToClipboard(txt);
                                return true;
                            }
                        } catch (e) {}
                        try {
                            if (navigator.clipboard && navigator.clipboard.writeText) {
                                navigator.clipboard.writeText(txt);
                                return true;
                            }
                        } catch (e) {}
                        return false;
                    }

                    function saveNoteSafe(txt) {
                        if (!txt) return false;
                        try {
                            if (window.SoulyNetBridge && typeof window.SoulyNetBridge.saveToNotes === 'function') {
                                window.SoulyNetBridge.saveToNotes(txt);
                                return true;
                            }
                        } catch (e) {}
                        return false;
                    }

                    function attachBubbleBar(turnEl) {
                        if (!turnEl || turnEl.getAttribute('data-sv5-bar') === '1') return;
                        turnEl.setAttribute('data-sv5-bar', '1');

                        var bar = document.createElement('div');
                        bar.className = 'sv5-bubble-bar';

                        var btnCopy = document.createElement('button');
                        btnCopy.type = 'button';
                        btnCopy.className = 'sv5-bubble-btn';
                        btnCopy.textContent = '📋 نسخ';
                        btnCopy.addEventListener('click', function(ev) {
                            ev.stopPropagation();
                            var txt = (turnEl.innerText || turnEl.textContent || '').trim();
                            if (copyTextSafe(txt)) {
                                btnCopy.textContent = '✓ نُسخ';
                                setTimeout(function() { btnCopy.textContent = '📋 نسخ'; }, 1100);
                            }
                        });

                        var btnNote = document.createElement('button');
                        btnNote.type = 'button';
                        btnNote.className = 'sv5-bubble-btn';
                        btnNote.textContent = '📝 حفظ للملاحظات';
                        btnNote.addEventListener('click', function(ev) {
                            ev.stopPropagation();
                            var txt = (turnEl.innerText || turnEl.textContent || '').trim();
                            if (saveNoteSafe(txt)) {
                                btnNote.textContent = '✓ حُفظ';
                                setTimeout(function() { btnNote.textContent = '📝 حفظ للملاحظات'; }, 1100);
                            }
                        });

                        bar.appendChild(btnCopy);
                        bar.appendChild(btnNote);
                        turnEl.appendChild(bar);
                    }

                    var bubbleObserver = null;
                    if (window.IntersectionObserver) {
                        bubbleObserver = new IntersectionObserver(function(entries) {
                            for (var i = 0; i < entries.length; i++) {
                                if (entries[i].isIntersecting) {
                                    attachBubbleBar(entries[i].target);
                                    bubbleObserver.unobserve(entries[i].target);
                                }
                            }
                        }, { rootMargin: '180px 0px' });
                    }

                    function enhanceDom() {
                        try {
                            var turns = document.querySelectorAll('model-response, user-query');
                            for (var t = 0; t < turns.length; t++) {
                                if (!turns[t].getAttribute('dir')) {
                                    turns[t].setAttribute('dir', 'auto');
                                }
                                if (turns[t].tagName && turns[t].tagName.toLowerCase() === 'model-response') {
                                    if (bubbleObserver) bubbleObserver.observe(turns[t]);
                                    else attachBubbleBar(turns[t]);
                                }
                            }

                            var pres = document.querySelectorAll('pre');
                            for (var j = 0; j < pres.length; j++) {
                                var pre = pres[j];
                                if (pre.getAttribute('data-souly-code-bar') === '1') continue;
                                pre.setAttribute('data-souly-code-bar', '1');

                                var lang = 'CODE';
                                var codeEl = pre.querySelector('code');
                                if (codeEl && codeEl.className) {
                                    var m = codeEl.className.match(/language-([a-zA-Z0-9_-]+)/);
                                    if (m && m[1]) lang = m[1].toUpperCase();
                                }

                                var bar = document.createElement('div');
                                bar.className = 'souly-code-bar';
                                bar.setAttribute('data-lang', lang);

                                var titleSpan = document.createElement('span');
                                titleSpan.textContent = '💻 ' + lang;

                                var btns = document.createElement('div');
                                btns.className = 'souly-code-bar-btns';

                                var btnCopy = document.createElement('button');
                                btnCopy.type = 'button';
                                btnCopy.className = 'souly-code-btn';
                                btnCopy.textContent = '📋 نسخ';
                                (function(targetPre, b) {
                                    b.addEventListener('click', function(ev) {
                                        ev.stopPropagation();
                                        var c = targetPre.querySelector('code');
                                        var raw = (c ? c.innerText : targetPre.innerText) || '';
                                        if (copyTextSafe(raw)) {
                                            b.textContent = '✓ نُسخ';
                                            setTimeout(function() { b.textContent = '📋 نسخ'; }, 1200);
                                        }
                                    });
                                })(pre, btnCopy);

                                var btnFold = document.createElement('button');
                                btnFold.type = 'button';
                                btnFold.className = 'souly-code-btn';
                                btnFold.textContent = '🔽 طي';
                                (function(targetPre, b) {
                                    b.addEventListener('click', function(ev) {
                                        ev.stopPropagation();
                                        var collapsed = targetPre.classList.toggle('souly-code-collapsed');
                                        b.textContent = collapsed ? '🔼 فتح' : '🔽 طي';
                                    });
                                })(pre, btnFold);

                                btns.appendChild(btnCopy);
                                btns.appendChild(btnFold);
                                bar.appendChild(titleSpan);
                                bar.appendChild(btns);

                                if (pre.parentNode) {
                                    pre.parentNode.insertBefore(bar, pre);
                                }
                            }
                        } catch (e) {}
                    }

                    window.__soulyInjectAndSend = function(text) {
                        try {
                            var editor = document.querySelector('div.ql-editor') ||
                                         document.querySelector('rich-textarea [contenteditable="true"]') ||
                                         document.querySelector('[contenteditable="true"][role="textbox"]') ||
                                         document.querySelector('textarea');
                            if (!editor) return 'NO_EDITOR';

                            editor.focus();
                            if (editor.tagName && editor.tagName.toLowerCase() === 'textarea') {
                                editor.value = text;
                            } else {
                                while (editor.firstChild) {
                                    editor.removeChild(editor.firstChild);
                                }
                                var lines = String(text || '').split(/\r?\n/);
                                for (var i = 0; i < lines.length; i++) {
                                    var p = document.createElement('p');
                                    p.textContent = lines[i] || '';
                                    if (!lines[i]) p.appendChild(document.createElement('br'));
                                    editor.appendChild(p);
                                }
                            }

                            try {
                                editor.dispatchEvent(new InputEvent('input', { bubbles: true, cancelable: true, data: text }));
                            } catch (e) {
                                editor.dispatchEvent(new Event('input', { bubbles: true }));
                            }
                            editor.dispatchEvent(new Event('change', { bubbles: true }));

                            setTimeout(function() {
                                var sendBtn = document.querySelector('button[aria-label*="Send" i]') ||
                                              document.querySelector('button[aria-label*="إرسال"]') ||
                                              document.querySelector('button.send-button') ||
                                              document.querySelector('button[data-test-id="send-button"]') ||
                                              document.querySelector('.send-button-container button');
                                if (sendBtn && !sendBtn.disabled) {
                                    sendBtn.click();
                                } else {
                                    var ke = new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true });
                                    editor.dispatchEvent(ke);
                                }
                            }, 130);

                            return 'OK';
                        } catch (err) {
                            return 'ERR:' + err.message;
                        }
                    };

                    window.__soulyCopyLastResponse = function() {
                        var nodes = document.querySelectorAll('.model-response-text, model-response .markdown, model-response');
                        if (!nodes.length) return 'EMPTY';
                        var last = nodes[nodes.length - 1];
                        var txt = (last.innerText || last.textContent || '').trim();
                        if (!txt) return 'EMPTY';
                        copyTextSafe(txt);
                        return 'COPIED:' + txt.length;
                    };

                    window.__soulyCopyLastCode = function() {
                        var nodes = document.querySelectorAll('pre code, pre');
                        if (!nodes.length) return 'EMPTY';
                        var last = nodes[nodes.length - 1];
                        var txt = (last.innerText || last.textContent || '').trim();
                        if (!txt) return 'EMPTY';
                        copyTextSafe(txt);
                        return 'COPIED:' + txt.length;
                    };

                    window.__soulyResendLastPrompt = function() {
                        var nodes = document.querySelectorAll('user-query .query-text, user-query');
                        if (!nodes.length) return 'EMPTY';
                        var last = nodes[nodes.length - 1];
                        var txt = (last.innerText || last.textContent || '').trim();
                        if (!txt) return 'EMPTY';
                        return window.__soulyInjectAndSend(txt);
                    };

                    if (!window.__soulySv5Loaded) {
                        window.__soulySv5Loaded = true;
                        var debounceTimer = null;
                        var scheduleEnhance = function() {
                            if (debounceTimer) clearTimeout(debounceTimer);
                            debounceTimer = setTimeout(function() {
                                enhanceDom();
                                window.__soulyTrimDom(window.__soulyTrimKeepCount);
                            }, 350);
                        };

                        enhanceDom();
                        window.__soulyTrimDom(window.__soulyTrimKeepCount);
                        if (window.MutationObserver && document.body) {
                            var obs = new MutationObserver(scheduleEnhance);
                            obs.observe(document.body, { childList: true, subtree: true });
                        }
                    } else {
                        enhanceDom();
                        window.__soulyTrimDom(window.__soulyTrimKeepCount);
                    }

                    return 'SV5_READY';
                } catch (e) {
                    return 'SV5_ERR:' + e.message;
                }
            })();
        """.trimIndent()
    }

    fun buildInjectAndSendCall(promptText: String): String {
        val quoted = JSONObject.quote(promptText)
        return "window.__soulyInjectAndSend ? window.__soulyInjectAndSend($quoted) : 'NOT_READY';"
    }

    fun buildTrimDomCall(turboEnabled: Boolean, keepCount: Int): String {
        val flag = if (turboEnabled) "true" else "false"
        val keep = keepCount.coerceIn(4, 60)
        return "window.__soulySetTrimMode ? window.__soulySetTrimMode($flag, $keep) : 0;"
    }

    fun buildSetHideInputCall(hide: Boolean): String {
        val flag = if (hide) "true" else "false"
        return "window.__soulySetHideNativeInput ? window.__soulySetHideNativeInput($flag) : 'NOT_READY';"
    }

    const val COPY_LAST_RESPONSE_JS = "window.__soulyCopyLastResponse ? window.__soulyCopyLastResponse() : 'NOT_READY';"
    const val COPY_LAST_CODE_JS = "window.__soulyCopyLastCode ? window.__soulyCopyLastCode() : 'NOT_READY';"
    const val RESEND_LAST_PROMPT_JS = "window.__soulyResendLastPrompt ? window.__soulyResendLastPrompt() : 'NOT_READY';"
}
