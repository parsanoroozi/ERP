// Print a snapshot outside modal/layout ancestors. Hidden retained modals must never print.
let selected = null

function isVisible(element) {
  for (let node = element; node; node = node.parentElement) {
    const style = getComputedStyle(node)
    if (style.display === 'none' || style.visibility === 'hidden') return false
  }
  return element.getClientRects().length > 0
}

export function clearPrintDocument() {
  document.getElementById('document-print-root')?.remove()
  document.body.classList.remove('printing-document')
}

export function preparePrintDocument(source = selected) {
  clearPrintDocument()
  const visible = [...document.querySelectorAll('.print-area')].filter(isVisible)
  const current = source && visible.includes(source) ? source : visible.at(-1)
  if (!current) return false
  const root = document.createElement('div')
  root.id = 'document-print-root'
  root.dir = getComputedStyle(current).direction
  root.style.fontFamily = getComputedStyle(current).fontFamily
  const copy = current.cloneNode(true)
  // Avoid duplicate DOM IDs while the snapshot exists.
  copy.removeAttribute('id')
  copy.querySelectorAll('[id]').forEach((node) => node.removeAttribute('id'))
  root.append(copy)
  document.body.append(root)
  document.body.classList.add('printing-document')
  return true
}

export async function printDocument(button) {
  // The footer button belongs to exactly one modal, even with multiple retained dialogs.
  const scope = button.closest('.ant-modal')
  const source = scope?.querySelector('.print-area')
  if (scope && (!source || !isVisible(source))) return
  await document.fonts.ready
  if (source) await Promise.all([...source.querySelectorAll('img')].map((image) => image.decode().catch(() => {})))
  selected = source
  try {
    if (preparePrintDocument()) window.print()
  } finally {
    selected = null
    clearPrintDocument()
  }
}

// Also support the browser's Print command / Ctrl+P, selecting the frontmost visible document.
window.addEventListener('beforeprint', () => {
  // Print media can hide the source modal before a second beforeprint event.
  // Keep the already prepared snapshot rather than re-selecting from print layout.
  if (!document.getElementById('document-print-root')) preparePrintDocument()
})
window.addEventListener('afterprint', clearPrintDocument)
