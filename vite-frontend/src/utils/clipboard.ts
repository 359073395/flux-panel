/**
 * Copies text to clipboard reliably in both HTTPS (navigator.clipboard)
 * and plain HTTP / HeroUI modal environments (textarea + execCommand fallback).
 */
export async function copyTextToClipboard(text: string): Promise<void> {
  if (!text) {
    throw new Error('复制内容为空');
  }

  if (typeof window !== 'undefined' && window.isSecureContext && navigator.clipboard?.writeText) {
    try {
      await navigator.clipboard.writeText(text);
      return;
    } catch {
      // Fall through to execCommand fallback
    }
  }

  const activeElement = document.activeElement as HTMLElement | null;
  const dialogContainer = activeElement?.closest('[role="dialog"]') as HTMLElement | null;
  const container = dialogContainer || document.body;

  const textarea = document.createElement('textarea');
  textarea.value = text;
  textarea.setAttribute('readonly', '');
  textarea.style.position = 'fixed';
  textarea.style.top = '0';
  textarea.style.left = '-9999px';
  textarea.style.width = '1px';
  textarea.style.height = '1px';
  textarea.style.opacity = '0';

  container.appendChild(textarea);

  let copied = false;
  try {
    textarea.focus({ preventScroll: true });
    textarea.select();
    textarea.setSelectionRange(0, textarea.value.length);
    copied = document.execCommand('copy');
  } finally {
    container.removeChild(textarea);
    if (activeElement && typeof activeElement.focus === 'function') {
      try {
        activeElement.focus({ preventScroll: true });
      } catch {
        // ignore focus restoration failure
      }
    }
  }

  if (!copied) {
    throw new Error('浏览器拒绝了剪贴板写入');
  }
}
