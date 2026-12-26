import MarkdownIt from 'markdown-it'
import katex from 'katex'
import {endpoint, routeTo, supportedImage} from './api.js'

// Raw HTML is never enabled. Only the manuscript's anchors, section breaks,
// and native disclosure blocks have special renderers.
const md = new MarkdownIt({html:false, linkify:false, typographer:false})
const escape = md.utils.escapeHtml
const formula = (tex, block) => {
  try {
    return katex.renderToString(tex, {displayMode:block, trust:false, strict:'ignore',
      throwOnError:true, maxExpand:400, maxSize:20, output:'htmlAndMathml'})
  } catch {return '<code class="math-error">' + escape(tex) + '</code>'}
}
md.inline.ruler.before('escape','inline_math', (s,silent) => {
  if (s.src[s.pos] !== '$' || /\s|\$/.test(s.src[s.pos+1])) return false
  const end=s.src.indexOf('$',s.pos+1)
  if (end === -1 || /[\s\\]/.test(s.src[end-1]) || s.src.slice(s.pos,end).includes('\n')) return false
  if (!silent) s.push('inline_math','',0).content=s.src.slice(s.pos+1,end)
  s.pos = end+1
  return true
})
md.renderer.rules.inline_math = (tokens,i) => formula(tokens[i].content,false)
md.block.ruler.before('fence','paper_block',(s,start,end,silent) => {
  const line = n => s.src.slice(s.bMarks[n]+s.tShift[n],s.eMarks[n]).trim()
  const v=line(start)
  let next=start+1, result=''
  const id=v.match(/^<a\s+id=["']([\p{L}\p{N}._:-]+)["']\s*><\/a>$/u)?.[1]
  if(id) result='<span class="anchor" data-target="'+escape(id)+'"></span>'
  else if (/^<!--\s*page\s*-->$/.test(v)) result='<div class="page-break"></div>'
  else if(v==='<details>' || v==='</details>') result=v
  else if(/^<summary>.*<\/summary>$/.test(v)) result='<summary>'+escape(v.slice(9,-10))+'</summary>'
  else if(v.startsWith('$$')) {
    let tex
    if(v.length>4 && v.endsWith('$$')) tex=v.slice(2,-2)
    else if(v==='$$'){
      while(next<end && line(next)!=='$$') next++
      if(next===end) return false
      tex=s.getLines(start+1,next,s.blkIndent,false)
      next++
    } else return false
    if(!silent) result=`<div data-line="${start+1}" class="display-math">${formula(tex,true)}</div>`
  } else return false
  if(!silent){
    const t=s.push('paper_block','',0)
    t.content=result
    t.map=[start,next]
    s.line=next
  }
  return true
},{alt:['paragraph','reference','blockquote','list']})
md.renderer.rules.paper_block=(t,i)=>t[i].content+'\n'
md.renderer.rules.image=(tokens,i,opts,env,renderer) => {
  const t=tokens[i], alt=escape(renderer.renderInlineAsText(t.children,opts,env))
  const target=routeTo(t.attrGet('src'),env.path)
  if (!target || !supportedImage.test(target.path)) return '[图片：'+alt+']'
  const info=env.images.get(target.path)
  const dims=info?.width && info?.height?'width="'+info.width+'" height="'+info.height+'" ':''
  return `<img ${dims}loading="lazy" decoding="async" alt="${alt}" data-image="${escape(target.path)}" src="${escape(env.fileUrl('image',target.path))}">`
}
md.renderer.rules.link_open=(tokens,i,opts,env,renderer)=>{
  const t=tokens[i], href=t.attrGet('href') || ''
  if(/^https?:\/\//i.test(href)) {
    t.attrSet('rel','noopener noreferrer')
    t.attrSet('target','_blank')
  } else {
    const target=routeTo(href,env.path)
    t.attrSet('href','#')
    if(target) {
      t.attrSet('data-path',target.path)
      t.attrSet('data-anchor',target.anchor)
      if(target.path.endsWith('.pdf')) t.attrSet('class','citation-link')
    }
  }
  return renderer.renderToken(tokens,i,opts)
}
md.renderer.rules.table_open=(ts,i,o,e,r)=>'<div class="table-wrap">'+r.renderToken(ts,i,o)
md.renderer.rules.table_close=()=>'</table></div>\n'
md.core.ruler.push('manuscript',(s)=>{
  let count=0, afterTitle=false
  for(let i=0; i<s.tokens.length; i++){
    const t=s.tokens[i], next=s.tokens[i+1]
    if (t.map && t.nesting===1 && !t.hidden && (t.level===0 || t.type==='tr_open' || t.type==='list_item_open')){
      t.attrSet('data-line',String(t.map[0]+1))
    }
    if(t.type==='heading_open'){
      const title=next.content.replace(/[*_`]/g,'').replace(/\[([^\]]+)\]\([^)]+\)/g,'$1')
      const level=Number(t.tag[1])
      t.attrSet('data-target',title)
      s.env.headings.push({line:t.map[0]+1, title, level})
      afterTitle=level===1 && !count
      count++
    }
    if(t.type==='paragraph_open' && next?.type==='inline'){
      const kids=next.children, line=next.content
      if (kids?.length===1 && kids[0].type==='image') {
        t.attrSet('class','figure')
        const target=routeTo(kids[0].attrGet('src'),s.env.path)
        if(!s.env.lead && !t.level && target && s.env.pictures?.has(target.path)){
          t.attrSet('class','figure lead-figure')
          s.env.lead={path:target.path,alt:kids[0].content}
        }
      }
      else if(/^\*\*图\s*\d/.test(line)) t.attrSet('class','caption')
      else if(afterTitle && line.length<95 && /^\*\*[^*\n]+\*\*$/.test(line)) t.attrSet('class','subtitle')
      else if(kids?.filter(c=>c.type==='link_open').length>=3 && /^\[.+?\]\(#/.test(line)) t.attrSet('class','jump-links')
    }
    if(t.type==='paragraph_open')afterTitle=false
  }
})
export function renderDoc(text,path,images=new Map(),fileUrl=endpoint,pictures){
  const env={path,images,fileUrl,headings:[],pictures}
  try {return {html:md.render(text,env),headings:env.headings,lead:env.lead}}
  catch {return {html:'<pre>'+escape(text)+'</pre>',headings:[]}}
}
