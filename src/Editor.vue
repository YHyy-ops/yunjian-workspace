<script setup>
import {onMounted, onBeforeUnmount, ref} from 'vue'
import {EditorView, keymap, drawSelection, highlightActiveLine, lineNumbers} from '@codemirror/view'
import {EditorState, EditorSelection, Compartment} from '@codemirror/state'
import {history, historyKeymap, defaultKeymap, undo, redo, indentMore, indentLess, indentWithTab} from '@codemirror/commands'
import {markdown} from '@codemirror/lang-markdown'
import {HighlightStyle, syntaxHighlighting} from '@codemirror/language'
import {tags as t} from '@lezer/highlight'
import {SearchQuery, search, setSearchQuery, findNext, findPrevious} from '@codemirror/search'

const props=defineProps({initial:String, markdown:Boolean, path:String})
const syntax=new Compartment()
async function applyLanguage(){
  let lang=null
  const ext=props.path.split('.').pop().toLowerCase()
  if(props.markdown)return
  switch(ext){
    case 'py':lang=(await import('@codemirror/lang-python')).python();break
    case 'c':case 'm':case 'h':case 'hpp':case 'cpp':case 'cc':case 'cxx':case 'ino':case 'cu':
      lang=(await import('@codemirror/lang-cpp')).cpp();break
    case 'ts':case 'tsx':case 'js':case 'jsx':case 'mjs':case 'cjs':
      lang=(await import('@codemirror/lang-javascript')).javascript({typescript:ext.startsWith('t'),jsx:ext.endsWith('x')});break
    case 'html':case 'htm':case 'vue':lang=(await import('@codemirror/lang-html')).html();break
    case 'xml':case 'uvproj':case 'uvprojx':case 'uvopt':case 'uvoptx':case 'xsd':case 'xsl':case 'plist':case 'vcxproj':case 'csproj':
      lang=(await import('@codemirror/lang-xml')).xml();break
    case 'css':lang=(await import('@codemirror/lang-css')).css();break
    case 'json':case 'ipynb':lang=(await import('@codemirror/lang-json')).json();break
    case 'java': lang=(await import('@codemirror/lang-java')).java();break
    case 'rs': lang=(await import('@codemirror/lang-rust')).rust();break
    case 'go': lang=(await import('@codemirror/lang-go')).go();break
    case 'yaml':case 'yml':lang=(await import('@codemirror/lang-yaml')).yaml();break
  }
  if(lang && view && !view.destroyed)view.dispatch({effects:syntax.reconfigure(lang)})
}
const emit=defineEmits(['edit','move','save','find','focused'])
const holder=ref()
let view
const style=HighlightStyle.define([
  {tag:[t.keyword,t.modifier,t.operatorKeyword],color:'var(--code-kw)'},
  {tag:[t.function(t.variableName),t.className,t.typeName,t.tagName],color:'var(--code-fn)'},
  {tag:[t.bool,t.number,t.null,t.literal],color:'var(--code-number)'},
  {tag:[t.string,t.regexp,t.special(t.string),t.attributeValue],color:'var(--code-str)'},
  {tag:[t.propertyName,t.attributeName],color:'var(--code-prop)'},
  {tag:t.heading,color:'var(--ink)',fontWeight:'700'},
  {tag:t.strong,color:'var(--ink)',fontWeight:'700'},
  {tag:t.emphasis,fontStyle:'italic'},
  {tag:[t.url,t.link],color:'var(--code-prop)'},
  {tag:t.monospace,color:'var(--code-number)'},
  {tag:[t.meta,t.processingInstruction,t.comment],color:'var(--code-note)'},
  {tag:t.strikethrough,textDecoration:'line-through'}
])
function currentLine(){
  if (!view) return 1
  const block=view.lineBlockAtHeight(Math.max(0,view.scrollDOM.scrollTop-view.documentPadding.top+12))
  return view.state.doc.lineAt(block.from).number
}
let scrollFrame
function moved(){
  cancelAnimationFrame(scrollFrame)
  scrollFrame=requestAnimationFrame(()=>emit('move',currentLine()))
}
function jump(line, focus=false){
  if(!view || !line) return
  const l = view.state.doc.line(Math.min(view.state.doc.lines,Math.max(1,line)))
  view.dispatch({...(focus ? {selection:{anchor:l.from}} : {}),
    effects:EditorView.scrollIntoView(l.from,{y:'start',yMargin:line===1?40:10})})
  if(focus) view.focus()
}
function refocus(){view?.focus()}
function updateSize(){view?.requestMeasure()}
function replace(value){
  view.dispatch({changes:{from:0,to:view.state.doc.length,insert:value},selection:{anchor:0}})
}
function command(key){
  if(!view) return
  view.focus()
  if(key==='undo' || key==='redo') return (key==='undo'?undo:redo)(view)
  const {state}=view,{from,to}=state.selection.main
  const chosen=state.sliceDoc(from,to)
  if (!props.markdown){
    if(key==='indent')return indentMore(view)
    if(key==='outdent')return indentLess(view)
    if(key.startsWith('symbol:')){
      const token=key.slice(7)
      const pair=token.length===2
      const insert=pair?token[0]+chosen+token[1]:token
      const start=from+1
      view.dispatch({changes:{from,to,insert},selection:EditorSelection.single(start,pair?start+chosen.length:start),
        userEvent:'input.type',scrollIntoView:true})
    }
    return
  }
  if (['heading','quote','list'].includes(key)){
    const start=state.doc.lineAt(from).from, end=state.doc.lineAt(to).to
    const prefix={heading:'## ',quote:'> ',list:'- '}[key]
    const lines=state.sliceDoc(start,end).split('\n')
    const remove=lines.every(l=>l.startsWith(prefix))
    const insert=lines.map(l=>remove?l.slice(prefix.length):prefix+l).join('\n')
    view.dispatch({changes:{from:start,to:end,insert},selection:{anchor:start+insert.length},scrollIntoView:true})
    return
  }
  const pairs={bold:['**','加粗文字','**'],italic:['*','斜体文字','*'],link:['[','链接文字','](https://)'],
    math:['$','x','$'],code:['`','代码','`'], image:['![','图片说明','](./插图/图片.png)']}
  if(!pairs[key])return
  const [before,placeholder,after]=pairs[key],content=chosen||placeholder
  let anchor=from+before.length, head=anchor+content.length
  if(key==='link' || key==='image'){anchor=head+2;head=from+before.length+content.length+after.length-1}
  view.dispatch({changes:{from,to,insert:before+content+after},
    selection:EditorSelection.single(anchor,head),scrollIntoView:true})
}
function setFind(term){
  if(!view) return
  view.dispatch({effects:setSearchQuery.of(new SearchQuery({search:term,literal:true,caseSensitive:false}))})
}
function find(forward=true){
  if (!view) return
  return (forward?findNext:findPrevious)(view)
}
onMounted(()=>{
  view=new EditorView({parent:holder.value,state:EditorState.create({
    doc:props.initial,extensions:[
      history(),drawSelection(),highlightActiveLine(),EditorView.lineWrapping,
      props.markdown?markdown():[syntax.of([]),lineNumbers()],syntaxHighlighting(style),search(),
      keymap.of([{key:'Mod-s',run:()=>{emit('save');return true}},
        {key:'Mod-f',run:()=>{emit('find');return true}}, ...(props.markdown?[]:[indentWithTab]), ...historyKeymap,...defaultKeymap]),
      EditorView.contentAttributes.of({'aria-label':props.markdown?'文稿编辑区':'代码编辑区',autocorrect:'off',autocapitalize:'off',spellcheck:'false'}),
      EditorView.updateListener.of(update=>{if(update.docChanged)emit('edit',update.state.doc.toString(),update.state.doc.lineAt(update.state.selection.main.head).number)}),
      EditorView.domEventHandlers({focus:()=>{emit('focused')}})
    ]
  })})
  applyLanguage().catch(()=>{})
  view.scrollDOM.addEventListener('scroll',moved,{passive:true})
})
onBeforeUnmount(()=>{cancelAnimationFrame(scrollFrame);view?.destroy()})
defineExpose({jump,refocus,command,currentLine,updateSize,replace,find,setFind})
</script>
<template><div ref="holder" class="source" :class="{codeview:!props.markdown}"></div></template>
