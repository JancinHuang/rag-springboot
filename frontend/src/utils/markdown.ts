import MarkdownIt from 'markdown-it'

/**
 * Shared Markdown renderer for assistant answers (LLM output is untrusted):
 * - html: false — raw HTML in the source is escaped, never rendered (XSS safe)
 * - linkify: true — plain URLs become links (opened in a new tab below)
 * - breaks: true — single newlines become <br>
 *
 * Incomplete markdown while streaming (e.g. an unclosed `**`) renders as literal
 * text instead of throwing, so the typewriter output stays tolerant.
 */
const md = new MarkdownIt({
  html: false,
  linkify: true,
  breaks: true,
})

// Wrap tables in a horizontal scroll container so wide tables fit the bubble.
const defaultTableOpen =
  md.renderer.rules.table_open ??
  ((tokens, idx, options, _env, self) => self.renderToken(tokens, idx, options))
const defaultTableClose =
  md.renderer.rules.table_close ??
  ((tokens, idx, options, _env, self) => self.renderToken(tokens, idx, options))
md.renderer.rules.table_open = (tokens, idx, options, env, self) =>
  `<div class="md-table-wrap">${defaultTableOpen(tokens, idx, options, env, self)}`
md.renderer.rules.table_close = (tokens, idx, options, env, self) =>
  `${defaultTableClose(tokens, idx, options, env, self)}</div>`

// External links open in a new tab without leaking the opener.
md.renderer.rules.link_open = (tokens, idx, options, _env, self) => {
  tokens[idx].attrSet('target', '_blank')
  tokens[idx].attrSet('rel', 'noopener noreferrer')
  return self.renderToken(tokens, idx, options)
}

export function renderMarkdown(content: string | null | undefined): string {
  if (!content) {
    return ''
  }
  return md.render(content)
}
