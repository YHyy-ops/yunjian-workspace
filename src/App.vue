<script setup>
import {computed, nextTick, onBeforeUnmount, onMounted, ref, shallowRef, watch, provide} from 'vue'
import { ArrowLeft, GitBranch, BookOpen, ArrowDownUp, Sun, Moon, Bookmark, BookmarkMinus, PanelLeftClose, IndentIncrease, IndentDecrease, FolderOpen, ChevronsUpDown, PanelLeft, ChevronDown, ChevronUp, ChevronLeft, ChevronRight, Clock3, History,
  Download, FileInput, RotateCw, Search, Ellipsis, Columns2, PencilLine, Eye, Save, X, FilePlus2, Check,
  Heading, Bold, Italic, List, Link2, Image as ImageIcon, Sigma, Code, TextQuote, Undo2, Redo2, CloudCheck,
  CloudUpload, CloudOff, LoaderCircle, CircleHelp, ListTree, FileQuestion, ZoomIn, ZoomOut, CircleAlert,
  Maximize, Minimize, Minus, Plus, Copy, ArchiveRestore } from 'lucide-vue-next'
import BookDirectory from './BookDirectory.vue'
import BookCover from './BookCover.vue'
import Segmented from './Segmented.vue'
import SplitHandle from './SplitHandle.vue'
import {two} from './books'
import {capture,turnLeaf} from './pageTurn'
import {bookmarkTransition,reveal,tween} from './motion'
import './writing.css'
import Sidebar from './Sidebar.vue'
import GitSync from './GitSync.vue'
import Editor from './Editor.vue'
import Reader from './Reader.vue'
import Pdf from './Pdf.vue'
import FileIcon from './FileIcon.vue'
import {scope,base,date,dir,downloadText,label,message,shortcuts,size,typeName,resolveRecord,entryFile} from './api'
import {renderDoc} from './markdown'

const props=defineProps({project:{type:Object,required:true},dark:Boolean,book:Object,start:Object})
const emit=defineEmits(['home','switcher','theme','view','cover'])
const workspaceRoot=ref()
const client=scope(props.project)
provide('workspace',client)
const {api,get,store,endpoint}=client
const pinned=ref(get('pins',props.project.pins||[]))
const noFiles=ref(false),syncOpen=ref(false),syncPanel=ref(),gitHint=ref(false)
const directory=ref(['directory','git'].includes(props.start.mode)), contents=ref()
const badges=shallowRef({}), last=ref(get('last',''))
const view=computed(()=>syncOpen.value?'git':directory.value?'directory':'writer')
watch(view,v=>emit('view',v),{immediate:true})
let badgeRequest=0
async function loadBadges(){
  const seq=++badgeRequest
  try{
    const data=await api('badges')
    if(seq===badgeRequest){
      badges.value=data
      gitHint.value=Object.keys(data).length>0
    }
  }catch{ /* The document remains available even if Git cannot read an index. */ }
}
function openGit(){
  if(busy.value||saving.value||syncOpen.value)return
  more.value=false
  if(narrow.value)sidebarOpen.value=false
  if(dirty.value){show('git-save');return}
  syncOpen.value=true
}
async function saveForGit(){
  hide()
  if(await save())openGit()
}
function gitState(s){
  gitHint.value=!!(s.changes||s.ahead||s.behind)
  branch.value=s.branch
}
async function syncFiles(){
  const here=snapshot()
  const fresh=await api('list')
  files.value=fresh.files
  branch.value=fresh.branch
  if(directory.value){noFiles.value=!fresh.files.length;return}
  if(dirty.value){changed.value=true;return}
  const same=fresh.files.find(f=>f.path===here.path)
  if(same){
    await openDoc(here,'replace')
    return
  }
  previous.value=[];next.value=[]
  const first=pins.value[0]||entryFile(fresh.files)
  doc.value=null;text.value='';changed.value=false
  if(first)await openDoc({path:first.path},'replace')
  else{noFiles.value=true;last.value='';store('last',null);document.title=props.project.name+' · 云笺 Workspace'}
}
// Keep the wide-screen preference separate from a temporary drawer. An IME
// resize must not close the drawer, reset the split or overwrite that preference.
const width=ref(innerWidth), narrow=computed(()=>width.value<950)
const docked=ref(get('sidebar',true)!==false), drawer=ref(false)
const sidebarOpen=computed({
  get:()=>!directory.value&&!focused.value&&(narrow.value?drawer.value:docked.value),
  set:value=>{
    if(narrow.value)drawer.value=value
    else {docked.value=value;store('sidebar',value)}
  }
})
const overlay=computed(()=>narrow.value&&sidebarOpen.value)
const sideButton=ref(), documentBox=ref(), pageWidth=ref(0)
let pageObserver
watch(documentBox,box=>{
  pageObserver?.disconnect()
  if(!box)return
  pageWidth.value=box.clientWidth
  pageObserver=new ResizeObserver(()=>{pageWidth.value=box.clientWidth})
  pageObserver.observe(box)
},{flush:'post'})
const side=ref(), reader=ref(), editor=ref(), pdf=ref(), dialog=ref(), moreButton=ref(), filenameInput=ref(), findInput=ref()
const files=shallowRef([]), branch=ref(''), doc=shallowRef(null), text=ref(''), mode=ref('read')
const connected=ref(true), busy=ref(false), refreshing=ref(false), saving=ref(false), changed=ref(false)
const path=computed(()=>doc.value?.path || ''), kind=computed(()=>doc.value?.kind)
const hasText=computed(()=>['md','text'].includes(kind.value)), markdown=computed(()=>kind.value==='md')
const word=computed(()=>kind.value==='word')
const canWrite=computed(()=>doc.value?.writable)
const dirty=computed(()=>hasText.value && text.value!==doc.value.text)
const dimensions=computed(()=>new Map(files.value.filter(f=>f.width).map(f=>[f.path,f])))
const pins=computed(()=>shortcuts(files.value,pinned.value).map(f=>({...f,
  title:props.project.labels?.[f.path]||f.title})))
function pin(file=path.value){
  if(!file)return
  const already=pinned.value.includes(file)
  const next=already?pinned.value.filter(p=>p!==file):[file,...pinned.value]
  more.value=false
  if(!store('pins',next))return alertUser('书签未保存，请检查本机空间','error')
  pinned.value=next
  alertUser(already?'已移除书签':'已添加书签')
}
const paired=computed(()=>files.value.find(f=>f.path===path.value.replace(markdown.value?/\.md$/i:/\.pdf$/i,markdown.value?'.pdf':'.md') && f.path!==path.value))
const dirs=computed(()=>{
  const all=new Set([''])
  for(const f of files.value){let d=dir(f.path);while(d){all.add(d);d=dir(d)}}
  return [...all].sort((a,b)=>a.localeCompare(b,'zh-Hans-CN'))
})
const fontSize=ref(Math.max(15,Math.min(24,+get('size',17)||17)))
const modal=ref(''), more=ref(false), focused=ref(false), toast=ref(''), toastKind=ref('')
const actions=[
  ['undo','撤销',Undo2],['redo','重做',Redo2],['heading','二级标题',Heading],['bold','加粗',Bold],
  ['italic','斜体',Italic],['list','列表',List],['quote','引用',TextQuote],['link','链接',Link2],
  ['image','图片',ImageIcon],['math','公式',Sigma],['code','行内代码',Code]
]
// Measure the actual toolbar, including a dragged split and a docked sidebar.
// Keep actions whole and leave one touch target for the complete format sheet.
const tools=ref(), toolWidth=ref(0)
watch(tools,(el,_,cleanup)=>{
  if(!el)return
  const observer=new ResizeObserver(([entry])=>{toolWidth.value=entry.contentRect.width})
  observer.observe(el)
  cleanup(()=>observer.disconnect())
},{flush:'post'})
const formats=actions.slice(2)
const slots=computed(()=>Math.max(1,Math.floor(toolWidth.value/39)))
const compact=computed(()=>markdown.value&&slots.value<formats.length)
const visibleActions=computed(()=>markdown.value
  ? compact.value?formats.slice(0,slots.value-1):formats
  : actions.slice(0,2))
function insertFormat(key){
  hide()
  format(key)
}
const symbols=['()','[]','{}','<>','""',"''",':',';','=','/','_','+','-']
const modes=computed(()=>[
  ['edit','写作',PencilLine],...(width.value>=680?[['split','分栏',Columns2]]:[]),['read','阅读',BookOpen]
])
const ratio=ref(Math.max(32,Math.min(68,Number(get('split',50))||50)))
const minSplit=computed(()=>Math.min(50,Math.max(32,34000/(pageWidth.value||width.value))))
const split=computed(()=>Math.min(100-minSplit.value,Math.max(minSplit.value,ratio.value)))
const leading=ref([1.65,1.9,2.15].includes(get('leading'))?get('leading'):1.9)
const panes=ref(), failedPhoto=ref(null), editMode=ref(get('write-mode','split'))
const picturePaths=computed(()=>new Set(files.value.filter(f=>f.kind==='image').map(f=>f.path)))
const chapters=computed(()=>files.value.filter(f=>f.kind==='md'))
const chapter=computed(()=>chapters.value.findIndex(f=>f.path===path.value))
const photoLayout=ref(get('photo-layout')==='inline'?'inline':'book')
function setPhotoLayout(value) {
  photoLayout.value=value
  store('photo-layout',value)
  nextTick(()=>reader.value?.measure())
}
const lead=computed(()=>photoLayout.value==='book'&&markdown.value&&mode.value==='read'&&rendered.value.lead?.path!==failedPhoto.value?rendered.value.lead:null)
const chapterCode=computed(()=>two(chapter.value+1)+' / '+two(chapters.value.length))
const spread=computed(()=>!!lead.value&&(pageWidth.value||width.value)>=680)
const changeCount=computed(()=>Object.keys(badges.value).length)
let swipe=null
function startSwipe(e) {
  swipe=null
  if(!markdown.value||mode.value!=='read'||e.touches.length!==1||e.target.closest('a,button,pre,table,.katex-display,summary,input')||!window.getSelection()?.isCollapsed)return
  const {clientX:x,clientY:y}=e.touches[0]
  swipe={x,y,time:performance.now()}
}
function endSwipe(e) {
  if(!swipe||e.touches.length||!window.getSelection()?.isCollapsed)return
  const {clientX:x,clientY:y}=e.changedTouches[0]
  const dx=x-swipe.x,dy=y-swipe.y
  if(Math.abs(dx)>65&&Math.abs(dx)>Math.abs(dy)*1.8&&performance.now()-swipe.time<650)turn(dx<0?1:-1)
  swipe=null
}
function turn(direction){
  const nextChapter=chapters.value[chapter.value+direction]
  if(!nextChapter||busy.value||mode.value!=='read')return
  guard(async()=>{
    const old=capture(panes.value)
    await openDoc({path:nextChapter.path,mode:'read'})
    if(path.value===nextChapter.path&&mode.value==='read'&&!modal.value)turnLeaf(old,panes.value,direction)
  })
}
function resizeSplit(v) {
  ratio.value=Math.max(minSplit.value,Math.min(100-minSplit.value,v))
  nextTick(()=>{editor.value?.updateSize();reader.value?.measure()})
}
function setLeading(v) {
  leading.value=v
  store('leading',v)
  nextTick(()=>reader.value?.measure())
}
const docReload=ref(0), wasEditing=ref(false), readProgress=ref(null)
const previous=ref([]),next=ref([]),currentLine=ref(1),pdfPage=ref(1),pdfOutline=shallowRef([]),imgZoom=ref(1),imgError=ref(false)
const rendered=shallowRef({html:'',headings:[]})
const headings=computed(()=>{
  if(kind.value==='pdf')return pdfOutline.value
  if(!word.value)return rendered.value.headings
  return doc.value.blocks.flatMap((b,i)=>b.level&&b.text?[{title:b.text,line:i+1,level:b.level}]:[])
})
const active=computed(()=>{
  let i=-1
  headings.value.forEach((h,j)=>{if(kind.value==='pdf'?h.page<=pdfPage.value:h.line<=currentLine.value)i=j})
  return i
})
const wordCount=computed(()=>((text.value.match(/[\p{Script=Han}\p{Script=Hiragana}\p{Script=Katakana}]|[A-Za-z0-9]+(?:[.-][A-Za-z0-9]+)*/gu)||[]).length).toLocaleString('zh-CN'))
const fileTitle=computed(()=>label(path.value))
const newName=ref(''), newDir=ref(''), newCopy=ref(false), formError=ref(''), historyBusy=ref(false)
const backups=ref([]), restored=ref(null), pendingDraft=ref(null), draftOK=ref(true)
const findOpen=ref(false), term=ref(''), findNum=ref(0),findTotal=ref(0)
const timedTerm=ref('')
let toastTimer,saveTimer,drawTimer,findTimer,savePositionTimer,syncTimer,checkTimer
let pending=null, opening=0, lastSync=''
const setupError=ref(''), missing=ref('')

function alertUser(info,status='ok'){
  toast.value=info;toastKind.value=status
  clearTimeout(toastTimer)
  toastTimer=setTimeout(()=>toast.value='',status==='error'?5500:2500)
}
function show(which){
  formError.value=''
  more.value=false
  modal.value=which
  nextTick(()=>{
    if(modal.value && !dialog.value.open)dialog.value.showModal()
    if(['create','copy'].includes(which))filenameInput.value?.focus()
  })
}
function hide(){
  if(saving.value)return
  dialog.value?.close()
  modal.value='';formError.value='';pending=null
}
function toggleSidebar(){
  const open=!sidebarOpen.value
  focused.value=false
  sidebarOpen.value=open
  if(!open&&narrow.value)nextTick(()=>sideButton.value?.focus({preventScroll:true}))
}
function sideTab(name){
  focused.value=false
  sidebarOpen.value=true
  more.value=false
  nextTick(()=>side.value?.[name]())
}
function toggleFocus(){
  drawer.value=false
  focused.value=!focused.value
}
watch(narrow,()=>{drawer.value=false})
watch([sidebarOpen,focused],([open])=>{
  if(directory.value || !documentBox.value)return
  const at=reader.value?.position()
  const sheet=documentBox.value
  nextTick(()=>{
    if(sheet!==documentBox.value)return
    editor.value?.updateSize()
    if(!narrow.value){
      reader.value?.restore(at)
      tween(sheet,[{transform:'translateX('+(open?-12:12)+'px)'},{transform:'none'}],215)
    }
  })
})
function format(key){editor.value?.command(key)}
function adjust(by){
  fontSize.value=by?Math.max(15,Math.min(24,fontSize.value+by)):17
  store('size',fontSize.value)
  nextTick(()=>{reader.value?.measure();editor.value?.updateSize()})
}
async function refresh(notify=false){
  if(refreshing.value)return
  refreshing.value=true
  try{
    const r=await api('list')
    files.value=r.files;branch.value=r.branch
    if(doc.value){
      const fresh=r.files.find(f=>f.path===path.value)
      changed.value=!fresh || fresh.modified!==doc.value.modified || fresh.size!==doc.value.size
    }
    connected.value=true
    if(notify){
      if(!directory.value && noFiles.value && r.files.length && !doc.value)await openDoc({path:entryFile(r.files).path},'replace')
      alertUser('已刷新 · '+r.files.length+' 个文件')
    }
  }catch(e){
    connected.value=false
    if(directory.value)setupError.value=message(e)
    else if(!doc.value)throw e
    if(notify)alertUser(message(e),'error')
  }finally{refreshing.value=false}
}
function cache(v=dirty.value){
  clearTimeout(saveTimer)
  if(!hasText.value)return true
  const key=client.draftKey(path.value)
  try{
    if(v)localStorage.setItem(key,JSON.stringify({text:text.value,version:doc.value.version}))
    else localStorage.removeItem(key)
    draftOK.value=true
    return true
  }catch{draftOK.value=false;return false}
}
function draftFor(at){
  try{
    const key=client.draftKey(at)
    return JSON.parse(localStorage.getItem(key))
  }catch{return null}
}
function draw(){
  clearTimeout(drawTimer)
  rendered.value=markdown.value?renderDoc(text.value,path.value,dimensions.value,endpoint,picturePaths.value):{html:'',headings:[]}
}
function edit(value,line){
  text.value=value
  clearTimeout(drawTimer);clearTimeout(saveTimer)
  if(mode.value==='split'){lastSync='editor';clearTimeout(syncTimer)}
  drawTimer=setTimeout(async()=>{
    draw()
    if(mode.value==='split'){
      await nextTick()
      lastSync='editor'
      clearTimeout(syncTimer)
      reader.value?.follow(line)
      currentLine.value=editor.value?.currentLine()||line
      syncTimer=setTimeout(()=>lastSync='',160)
    }
  },155)
  saveTimer=setTimeout(()=>cache(),250)
}
function snapshot(){
  return {path:path.value,mode:mode.value,line:currentLine.value,page:pdfPage.value,y:reader.value?.y()}
}
function storePosition(){
  if(!doc.value||busy.value)return
  const pos=mode.value==='edit'?null:reader.value?.position()
  store('pos:'+path.value,{line:currentLine.value,pos})
}
function move(from,line){
  if(lastSync && lastSync!==from)return
  if((mode.value==='read'&&from==='editor')||(mode.value==='edit'&&from==='reader'))return
  currentLine.value=line
  clearTimeout(savePositionTimer)
  savePositionTimer=setTimeout(storePosition,600)
  if(mode.value!=='split') return
  lastSync=from
  clearTimeout(syncTimer)
  if(from==='editor')reader.value?.jump(line)
  else if(Math.abs((editor.value?.currentLine()||0)-line)>1)editor.value?.jump(line)
  syncTimer=setTimeout(()=>lastSync='',140)
}
function goto(line,focus=false,highlight=false){
  if(!line)return
  currentLine.value=line
  lastSync='both'
  clearTimeout(syncTimer)
  if(mode.value!=='edit')reader.value?.jump(line,highlight)
  if(mode.value!=='read')editor.value?.jump(line,focus)
  syncTimer=setTimeout(()=>lastSync='',highlight?340:180)
}
function jump(entry){
  if(narrow.value)sidebarOpen.value=false
  if(kind.value==='pdf')pdf.value?.go(entry.page)
  else goto(entry.line,mode.value==='edit',true)
}
async function changeMode(to){
  if(!markdown.value || mode.value===to)return
  const from=mode.value
  const at=from!=='edit'?reader.value?.position():null
  const line=currentLine.value
  const initial=!wasEditing.value
  if(to==='split'&&width.value<680)to='edit'
  if(to!=='edit')draw()
  if(to!=='read'){editMode.value=to;store('write-mode',to)}
  closeFind()
  if(to!=='read')wasEditing.value=true
  mode.value=to
  props.book?.rememberView(to)
  await nextTick()
  editor.value?.updateSize()
  if(to!==mode.value || !doc.value)return
  goto(line,to==='edit'&&initial)
  if(at&&to!=='edit')reader.value?.restore(at)
  if(to==='edit'&&!initial)editor.value?.refocus()
  const box=documentBox.value
  if(!box)return
  // Slide only the changing pane. Selection, undo history and IME state live
  // in the same CodeMirror instance between all three modes.
  const left=box.querySelector('.source'),right=box.querySelector('.reading-view')
  if(to==='split'){
    const dx=left?.offsetWidth||0
    reveal(from==='read'?left:right,from==='read'?-16:16,0,210)
    tween(box.querySelector('.split-handle'),[
      {transform:'translateX('+(from==='read'?-dx:box.clientWidth-dx)+'px)',opacity:.2},
      {transform:'none',opacity:1}
    ],210)
  }else{
    const pane=to==='edit'?left:right
    const dx=to==='edit'?-14:14
    if(from==='split')tween(pane,[{transform:'translateX('+dx+'px)'},{transform:'none'}],210)
    else reveal(pane,dx,0,210)
  }
}
async function save(){
  if(!dirty.value)return true
  if(saving.value || busy.value || !canWrite.value)return false
  saving.value=true
  const content=text.value, at=path.value
  try{
    const result=await api('save',{}, {path:at,version:doc.value.version,text:content})
    if(path.value!==at)return false
    doc.value={...result,text:content}
    files.value=files.value.map(f=>f.path===at?result:f)
    changed.value=false
    cache()
    connected.value=true
    gitHint.value=true
    loadBadges()
    alertUser('已保存到本机')
    return !dirty.value
  }catch(e){
    cache()
    if(e.status===409){
      changed.value=true
      show('conflict')
    } else {
      if(e instanceof TypeError)connected.value=false
      formError.value=message(e)
      alertUser(message(e),'error')
    }
    return false
  }finally{saving.value=false}
}
function guard(cb){
  if(saving.value||busy.value)return
  if(dirty.value){
    pending=cb
    show('pending')
  }else cb()
}
async function proceed(saveIt){
  const todo=pending
  if(saveIt && !(await save()))return
  if(!saveIt && !cache()){formError.value='本机无法保留草稿，请先保存或导出';return}
  hide();todo?.()
}
function followLink(requested,anchor=''){
  const resolved=resolveRecord(requested,files.value)
  if(!resolved){
    missing.value=base(requested)
    show('missing')
    return
  }
  if(resolved!==requested)alertUser('原链接路径已变，已按仓库中的同名路径定位')
  go(resolved,anchor)
}
function go(path,anchor=''){
  if(!path||busy.value||saving.value)return
  more.value=false
  if(narrow.value)sidebarOpen.value=false
  if(path===doc.value?.path){
    if(anchor)openAnchor(anchor,true)
    return
  }
  guard(()=>openDoc({path,anchor}))
}
function historyMove(backward=true){
  const from=backward?previous:next
  if(!from.value.length)return
  const target=from.value.at(-1)
  const run=()=>openDoc(target,backward?'prev':'next')
  if(target.path===path.value)run()
  else guard(run)
}
function trail(nav){
  if(!doc.value || nav==='replace')return
  if(nav==='next'){next.value.pop();previous.value.push(snapshot())}
  else if(nav==='prev'){previous.value.pop();next.value.push(snapshot())}
  else{previous.value.push(snapshot());next.value=[]}
  if(previous.value.length>100)previous.value.shift()
}
async function openAnchor(anchor,record=false){
  if(record)trail('new')
  if(kind.value==='pdf'){
    const page=Number(anchor.match(/page=(\d+)/)?.[1])
    if(page)pdf.value?.go(page)
    return
  }
  if(mode.value==='edit')await changeMode('read')
  const line=reader.value?.anchor(anchor)
  if(line){currentLine.value=line;if(mode.value==='split')editor.value?.jump(line)}
  else alertUser('未找到对应章节','error')
}
async function openDoc(target,nav='new',discard=false){
  if(narrow.value)sidebarOpen.value=false
  more.value=false
  const at=target.path, item=files.value.find(f=>f.path===at)
  if(!item){
    if(doc.value)alertUser('未找到文件：'+base(at),'error')
    else setupError.value='工作区中没有可打开的文件'
    return
  }
  if(nav!=='replace' && path.value===at){
    trail(nav)
    if(item.kind==='pdf')pdf.value?.go(target.page)
    else if(hasText.value||word.value){
      await changeMode(target.mode||'read')
      goto(target.line||1)
      if(target.y!=null && mode.value!=='edit')reader.value?.setY(target.y)
    }
    return
  }
  const id=++opening
  storePosition()
  busy.value=true;closeFind()
  try{
    let firstText=item.kind==='md'||item.kind==='text'
    let data=item
    if(item.kind==='word'){
      try{data={...item,...await api('word',{path:at})}}
      catch(e){
        if(![413,415].includes(e.status))throw e
        data={...item,kind:'binary',writable:false,reason:message(e)}
      }
    }else if(firstText){
      try{data=await api('text',{path:at})}
      catch(e){
        if(![413,415].includes(e.status))throw e
        data={...item,kind:'binary',writable:false,reason:e.message}
        firstText=false
      }
    }
    if(opening!==id)return
    if(discard)cache(false)
    trail(nav)
    clearTimeout(saveTimer);clearTimeout(drawTimer)
    pendingDraft.value=null;draftOK.value=true
    const draft=firstText&&!discard?draftFor(at):null
    const matched=draft && draft.version===data.version && draft.text!==data.text
    if(draft && !matched && draft.text!==data.text)pendingDraft.value=draft
    text.value=matched?draft.text:data.text||''
    docReload.value++
    failedPhoto.value=null
    doc.value=data
    pdfOutline.value=[]
    imgZoom.value=1;imgError.value=false;changed.value=false
    const pdfAnchor=Number(target.anchor?.match(/page=(\d+)/)?.[1])
    pdfPage.value=pdfAnchor||target.page||get('page:'+at,1)
    const saved=get('pos:'+at)
    const line=target.line||saved?.line||1
    currentLine.value=line
    mode.value=data.kind==='md'?(target.mode || (matched?'edit':'read')):data.kind==='text'?'edit':'read'
    if(mode.value==='split'&&width.value<680)mode.value='edit'
    wasEditing.value=mode.value!=='read'
    draw()
    if(matched)alertUser('已恢复上次未保存的草稿')
    if(discard||draft?.text===data.text)cache(false)
    const travel=directory.value&&bookmarkTransition(workspaceRoot.value)
    directory.value=false
    last.value=at
    store('last',at)
    store('last-read-only',!data.writable)
    props.book?.rememberView(mode.value)
    readProgress.value=null
    noFiles.value=false
    document.title=base(at)+' · '+props.project.name+' · 云笺 Workspace'
    setupError.value=''
    await nextTick()
    if(travel)travel()
    else reveal(workspaceRoot.value.querySelector('.writing-sheet'),0,5)
    if(target.anchor && (data.kind==='md'||word.value))await openAnchor(target.anchor)
    else if(firstText||word.value){
      goto(line)
      if(!target.line && saved?.pos && mode.value!=='edit')reader.value?.restore(saved.pos)
      if(target.y!=null && mode.value!=='edit')reader.value?.setY(target.y)
    }
    if(pendingDraft.value)show('stale')
  }catch(e){
    if(e.name==='AbortError')return
    if(doc.value||directory.value)alertUser(message(e),'error')
    else setupError.value=message(e)
  }finally{if(id===opening)busy.value=false}
}
function openEntry(item,edit=false){
  if(!item||saving.value||busy.value)return
  const mode=edit&&item.writable?(item.kind==='md'&&width.value>=680&&editMode.value!=='edit'?'split':'edit'):undefined
  return openDoc({path:item.path,mode},'replace')
}
function resume() {
  const current=files.value.find(f=>f.path===last.value)
  const first=current||pins.value[0]||entryFile(files.value)
  // A readable Markdown document can also be edited. Resume the last
  // activity, while a matching unsaved draft always takes priority.
  if(first)return openEntry(first,!!current&&props.start.mode!=='file'&&get('last-view')!=='read')
  directory.value=true
  noFiles.value=true
}
async function reloadDirectory(notify=false){
  setupError.value=''
  await refresh(notify)
  if(directory.value)loadBadges()
}
function showDirectory(){
  guard(()=>{
    const travel=bookmarkTransition(workspaceRoot.value)
    storePosition()
    closeFind()
    more.value=false
    focused.value=false
    drawer.value=false
    previous.value=[];next.value=[]
    clearTimeout(drawTimer)
    clearTimeout(saveTimer)
    doc.value=null;text.value='';pendingDraft.value=null;changed.value=false
    rendered.value={html:'',headings:[]}
    directory.value=true
    document.title=props.project.name+' · 云笺 Workspace'
    reloadDirectory()
    if(travel)nextTick(travel)
  })
}
async function init(){
  setupError.value=''
  try{
    await refresh()
    if(directory.value) {
      if(props.start.mode==='git')openGit()
      else loadBadges()
      return
    }
    if(props.start.mode==='file'){
      const f=files.value.find(f=>f.path===props.start.path)
      if(f)return await openEntry(f)
      directory.value=true
      alertUser('文件已移动，请在目录中重新选择','error')
      return
    }
    await resume()
    loadBadges()
  }catch(e){setupError.value=message(e)}
}
async function reload(discard=false){
  more.value=false
  if(dirty.value&&!discard){show('discard');return}
  const here=snapshot()
  hide()
  await refresh(true)
  await openDoc(here,'replace',discard)
}
function newDoc(copy=false){
  newName.value=copy?base(path.value).replace(/(\.[^.]+)?$/,' - 副本$1'):''
  newDir.value=copy?dir(path.value):''
  newCopy.value=copy
  show(copy?'copy':'create')
}
async function create(){
  const name=newName.value.trim()
  if(!name||/^[.~]|[\/\\\u0000-\u001f]/.test(name)||new TextEncoder().encode(name).length>248){
    formError.value='请填写有效的文件名，不要包含路径或斜杠'
    return
  }
  const full=name.includes('.') || /^(makefile|dockerfile|license)$/i.test(name)?name:name+'.md'
  const file=(newDir.value?newDir.value+'/':'')+full
  const content=newCopy.value?text.value:/\.md$/i.test(full)?'# '+full.slice(0,-3)+'\n\n':''
  if(dirty.value&&!cache()){formError.value='草稿无法暂存，请先保存';return}
  saving.value=true
  try{
    const result=await api('create',{}, {path:file,text:content})
    files.value=[...files.value,result]
    gitHint.value=true
    loadBadges()
    if(newCopy.value)cache(false)
    saving.value=false
    hide()
    await openDoc({path:file, mode:'edit'})
    alertUser('已创建 '+base(file))
  }catch(e){formError.value=message(e)}finally{saving.value=false}
}
async function historyList(){
  show('history')
  backups.value=[];restored.value=null;historyBusy.value=true
  try{backups.value=(await api('history',{path:path.value})).entries}
  catch(e){formError.value=message(e)}
  finally{historyBusy.value=false}
}
async function showBackup(entry){
  historyBusy.value=true
  try{restored.value={...entry,...await api('history',{path:path.value,id:entry.id})}}
  catch(e){formError.value=message(e)}
  finally{historyBusy.value=false}
}
async function replaceDraft(content){
  hide()
  if(markdown.value)await changeMode('edit')
  await nextTick()
  editor.value?.replace(content)
  cache()
  alertUser('已载入为草稿，保存后才会更新本机文件')
}
function openFind(){
  more.value=false;findOpen.value=true
  nextTick(()=>{findInput.value?.focus();findInput.value?.select()})
}
function closeFind(){
  findOpen.value=false;term.value='';timedTerm.value=''
  editor.value?.setFind('')
}
function findStep(forward=true){
  if(!term.value)return
  if(mode.value==='edit'){
    editor.value?.find(forward)
    if(findTotal.value)findNum.value=((findNum.value-1+findTotal.value+(forward?1:-1))%findTotal.value)+1
  }else reader.value?.selectMatch(forward?1:-1)
}
watch(term,value=>{
  clearTimeout(findTimer)
  findTimer=setTimeout(()=>{
    timedTerm.value=value
    if(mode.value==='edit'){
      editor.value?.setFind(value)
      findTotal.value=value?text.value.toLowerCase().split(value.toLowerCase()).length-1:0
      findNum.value=findTotal.value?1:0
      if(findTotal.value)editor.value?.find()
    }
  },130)
})
function results(i,n){if(mode.value!=='edit'){findNum.value=i;findTotal.value=n}}
function importFile(){
  more.value=false
  guard(chooseFile)
}
async function chooseFile(){
  try {
    const result=await api('importFile')
    if (result.cancelled) return
    files.value=[...files.value.filter(f=>f.path!==result.path),result]
    gitHint.value=true
    loadBadges()
    await openDoc({path:result.path})
    alertUser('已导入 '+base(result.path))
  } catch(e){alertUser(message(e),'error')}
}
function download(){
  more.value=false
  if(hasText.value&&dirty.value){downloadText(path.value,text.value);return}
  api('export',{path:path.value}).catch(e=>alertUser(message(e),'error'))
}
function keys(e){
  if(document.querySelector('dialog[open]') || e.isComposing)return
  if(directory.value){
    if(e.key==='Escape')contents.value?.back()
    if((e.metaKey||e.ctrlKey)&&['k','f'].includes(e.key.toLowerCase())){e.preventDefault();contents.value?.toggleSearch()}
    return
  }
  if(e.key==='Escape'){
    if(more.value)more.value=false
    else if(findOpen.value)closeFind()
    else if(overlay.value)toggleSidebar()
    else if(focused.value)toggleFocus()
  }
  if(e.defaultPrevented || !(e.metaKey||e.ctrlKey))return
  switch(e.key.toLowerCase()){
    case 'k': e.preventDefault();sideTab('search');break
    case 's': e.preventDefault();save();break
    case 'f': if(canWrite.value||word.value){e.preventDefault();openFind()}break
  }
}
function outside(e){if(!moreButton.value?.contains(e.target))more.value=false}
function layout(){
  const rotating=width.value!==innerWidth
  const at=rotating&&reader.value?.position()
  width.value=innerWidth
  if(at)nextTick(()=>reader.value?.restore(at))
  if(width.value<680&&mode.value==='split')changeMode('edit')
  const vv=window.visualViewport
  if(vv && vv.scale<=1.01){
    document.documentElement.style.setProperty('--screen',Math.round(vv.height)+'px')
    document.documentElement.style.setProperty('--screen-top',Math.round(vv.offsetTop)+'px')
  }
}
function beforeLeave(e){
  if(dirty.value){cache();e.preventDefault();e.returnValue=''}
}
function background(){
  if(document.hidden){if(dirty.value)cache();storePosition()}
  else refresh()
}
function online(){refresh()}
function paused(){if(dirty.value)cache();storePosition()}
onMounted(()=>{
  window.addEventListener('keydown',keys)
  window.addEventListener('pointerdown',outside)
  window.addEventListener('resize',layout)
  window.visualViewport?.addEventListener('resize',layout)
  window.visualViewport?.addEventListener('scroll',layout)
  window.addEventListener('beforeunload',beforeLeave)
  document.addEventListener('visibilitychange',background)
  window.addEventListener('online',online)
  window.addEventListener('yj-pause',paused)
  checkTimer=setInterval(()=>{if(!document.hidden&&!busy.value&&!saving.value&&doc.value)refresh()},60000)
  layout();init()
})
function leave(cb){
  if(syncOpen.value && !syncPanel.value?.close())return
  more.value=false
  if(busy.value&&!doc.value){opening++;cb();return}
  guard(()=>{storePosition();cb()})
}
function back(){
  if (more.value) {more.value=false;return true}
  if (findOpen.value) {closeFind();return true}
  if (overlay.value) {toggleSidebar();return true}
  if (focused.value) {toggleFocus();return true}
  if(directory.value)return contents.value?.back()||false
  if(kind.value==='image'&&previous.value.length){historyMove();return true}
  showDirectory()
  return true
}
defineExpose({leave,back})
onBeforeUnmount(()=>{
  opening++
  pageObserver?.disconnect()
  clearInterval(checkTimer)
  for(const timer of [toastTimer,saveTimer,drawTimer,findTimer,savePositionTimer,syncTimer])clearTimeout(timer)
  window.removeEventListener('keydown',keys)
  window.removeEventListener('pointerdown',outside)
  window.removeEventListener('resize',layout)
  window.visualViewport?.removeEventListener('resize',layout)
  window.visualViewport?.removeEventListener('scroll',layout)
  window.removeEventListener('beforeunload',beforeLeave)
  document.removeEventListener('visibilitychange',background)
  window.removeEventListener('online',online)
  window.removeEventListener('yj-pause',paused)
})
</script>

<template>
 <div ref="workspaceRoot" class="workspace" :class="{'git-active':syncOpen,'side-open':sidebarOpen,'zen':focused}" :style="{'--font':fontSize+'px','--split':split+'%','--leading':leading}">
  <BookDirectory v-if="directory&&book" ref="contents" :book="book" :files="files" :last="last" :badges="badges"
    :loading="refreshing" :busy="busy||saving" :error="setupError" @error="alertUser($event,'error')" @home="emit('home')"
    @git="openGit" @new="newDoc(false)" @import="importFile" @resume="resume" @refresh="reloadDirectory(true)"
    @cover="emit('cover',$event)" @open="openEntry"/>
  <template v-else>
  <main class="workspace-main writing-room" :class="{'has-photo':!!lead,'two-leaves':spread}" :data-mode="mode" :data-kind="kind">
    <header class="toolbar" :inert="overlay?'':undefined">
      <button class="icon repo-home" title="返回目录" aria-label="返回目录" @click="showDirectory"><ArrowLeft/></button>
      <button class="icon open-sidebar" ref="sideButton" @click="toggleSidebar" :aria-expanded="sidebarOpen" aria-controls="navigator"
        :aria-label="sidebarOpen?'收起侧边栏':'打开文件和大纲'" :title="sidebarOpen?'收起侧边栏':'打开文件和大纲'">
        <PanelLeftClose v-if="sidebarOpen"/><PanelLeft v-else/>
      </button>
      <div class="current-doc">
        <button class="title-button" :title="path+' · 切换仓库'" @click="emit('switcher')" aria-label="切换仓库">
          <span class="jb-slab" v-if="book"><BookCover :book="book" mini/></span>
          <span class="doc-label"><small class="one-line">{{project.name}}</small><b class="one-line">{{fileTitle||'目录'}}</b></span>
          <i v-if="dirty" class="dot-mark"></i><ChevronDown :size="14"/>
        </button>
      </div>
      <div class="nav" v-if="previous.length||next.length">
        <button class="icon" title="返回" aria-label="返回" :disabled="!previous.length" @click="historyMove(true)"><ChevronLeft/></button>
        <button class="icon next" title="前进" aria-label="前进" :disabled="!next.length" @click="historyMove(false)"><ChevronRight/></button>
      </div>
      <Segmented v-if="markdown" class="doc-modes" :model-value="mode" :options="modes" label="文稿视图" @update:model-value="changeMode"/>
      <button class="jb-sub git-button" @click="openGit" :disabled="busy||saving" aria-label="Git 同步" title="Git 同步 · 拉取、提交与推送">
        <GitBranch/><span>Git</span><span v-if="changeCount" class="jb-num has">{{changeCount>=1500?'1500+':changeCount}}</span>
        <i v-else-if="gitHint" class="dot-mark"></i>
      </button>
      <button v-if="canWrite&&(dirty||mode!=='read')" class="save-doc" :class="dirty?'jb-action':'jb-sub'" :disabled="saving || busy" @click="dirty?save():alertUser('当前文件已保存')"
        title="保存到本机 (⌘/Ctrl S)" aria-label="保存">
        <LoaderCircle v-if="saving" class="spin"/><Save v-else/><span>保存</span>
      </button>
      <button v-else-if="markdown&&canWrite" class="jb-sub save-doc set-type" aria-label="排版设置" title="排版设置" @click="show('typography')"><b>Aa</b><span>排版</span></button>
      <a v-else-if="!canWrite&&doc" class="jb-sub save-doc export-doc" :href="endpoint('download',path)" title="导出原文件" aria-label="导出原文件" download>
        <Download/><span>导出</span>
      </a>
      <div class="more" ref="moreButton">
        <button class="icon" title="更多操作" aria-label="更多操作" :aria-expanded="more" :class="{current:more}" @click="more=!more"><Ellipsis/></button>
        <div v-if="more" class="menu" role="menu">
          <div class="menu-info" v-if="doc"><strong>{{base(path)}}</strong><small>{{size(doc.size)}} · {{date(doc.modified)}}</small></div>
          <button @click="showDirectory"><BookOpen/>返回目录</button>
          <button @click="more=false;emit('home')"><ArrowLeft/>返回我的仓库</button>
          <button @click="more=false;refresh(true)" :disabled="refreshing"><RotateCw :class="{spin:refreshing}"/>刷新文件列表</button>
          <button @click="sideTab('locate')"><PanelLeft/>定位当前文件</button>
          <button v-if="previous.length" @click="historyMove(true)"><ChevronLeft/>上一个位置</button>
          <button v-if="next.length" @click="historyMove(false)"><ChevronRight/>下一个位置</button>
          <button @click="openGit"><ArrowDownUp/>Git 同步与提交</button>
          <button v-if="doc" @click="pin()"><BookmarkMinus v-if="pinned.includes(path)"/><Bookmark v-else/>{{pinned.includes(path)?'移除文件书签':'添加文件书签'}}</button>
          <button v-if="canWrite||word" @click="openFind"><Search/>在文中查找<kbd>⌘ F</kbd></button>
          <button v-if="paired" @click="go(paired.path)"><FileIcon :file="paired"/>{{markdown?'查看配套 PDF':'打开 Markdown 原稿'}}</button>
          <button @click="sideTab('showOutline')" v-if="markdown||kind==='pdf'||(word&&headings.length)"><ListTree/>查看大纲</button>
          <button v-if="doc" @click="more=false;toggleFocus()"><component :is="focused?Minimize:Maximize"/>{{focused?'退出专注模式':'专注模式'}}</button>
          <hr v-if="doc">
          <button v-if="doc" @click="reload(false)"><RotateCw/>重新加载本机文件</button>
          <button v-if="canWrite" @click="historyList"><History/>保存历史</button>
          <button v-if="canWrite" @click="newDoc(true)"><Copy/>另存为新文件</button>
          <button v-if="doc" @click="download"><Download/>{{dirty?'导出当前草稿':'导出原文件'}}</button>
          <hr>
          <button @click="newDoc(false)"><FilePlus2/>新建文件</button>
          <button @click="importFile"><FileInput/>从平板导入文件</button>
          <button @click="more=false;emit('switcher')"><ChevronsUpDown/>切换仓库</button>
          <button @click="more=false;emit('theme')"><Sun v-if="dark"/><Moon v-else/>{{dark?'浅色模式':'深色模式'}}</button>
          <button @click="show('help')"><CircleHelp/>工作台说明</button>
        </div>
      </div>
    </header>
    <div class="progress" v-if="busy"></div>
    <div v-if="!connected || changed || !draftOK" class="alert-line" role="alert">
      <CircleAlert :size="17"/>
      <span>{{!draftOK?'草稿暂存失败，请及时保存或导出。':!connected?'本机文件暂时无法读取，请先导出草稿。':'本机文件有变化，当前内容已保留。'}}</span>
      <button v-if="!connected" @click="refresh(true)">重新连接</button>
      <button v-else-if="changed" @click="dirty?show('conflict'):reload(false)">查看更新</button>
    </div>
    <div class="find-line" v-if="findOpen">
      <Search :size="17"/><input ref="findInput" v-model="term" placeholder="在文中查找" aria-label="在文中查找" @keydown.enter="findStep(!$event.shiftKey)">
      <span v-if="term">{{findNum}} / {{findTotal}}</span>
      <button class="icon" @click="findStep(false)" aria-label="上一个匹配"><ChevronUp/></button>
      <button class="icon" @click="findStep(true)" aria-label="下一个匹配"><ChevronDown/></button>
      <button class="icon" @click="closeFind" aria-label="关闭查找"><X/></button>
    </div>
    <div class="desk-area" :class="{'with-dock':sidebarOpen&&!narrow}">
      <Transition name="scrim"><div class="shade" v-if="overlay" @click="toggleSidebar"></div></Transition>
      <Transition name="rail">
        <Sidebar ref="side" v-show="sidebarOpen" :visible="sidebarOpen" :overlay="narrow" :mode="mode"
          :current="path" :pins="pins" :files="files" :branch="branch" :outline="headings" :active="active"
          :isPdf="kind==='pdf'" :online="connected" :dirty="dirty" @sync="openGit" @pin="pin"
          @toggle="toggleSidebar" @open="go" @create="newDoc(false)" @jump="jump"/>
      </Transition>
      <div class="desk-document" ref="documentBox" :inert="overlay?'':undefined">
    <template v-if="doc">
      <section v-if="hasText||word" class="writing-sheet" :class="{'is-split':mode==='split'}">
        <div class="format-row" v-if="mode!=='read'&&canWrite">
        <div class="edit-bar" :class="{coding:!markdown}">
          <div class="edit-tools" ref="tools" :class="{'md-tools':markdown}">
            <template v-for="[key,title,icon] of visibleActions" :key="key">
              <span v-if="key==='link'&&markdown&&toolWidth>=390" class="sep"></span>
              <button class="icon" :title="title" :aria-label="title" @mousedown.prevent @click="format(key)"><component :is="icon"/></button>
            </template>
            <button v-if="compact" class="icon" aria-label="更多格式" title="更多格式" aria-haspopup="dialog" @mousedown.prevent @click="show('formats')"><Ellipsis/></button>
            <template v-if="!markdown">
              <span class="sep"></span>
              <button class="icon" title="减少缩进" aria-label="减少缩进" @mousedown.prevent @click="format('outdent')"><IndentDecrease/></button>
              <button class="icon" title="增加缩进" aria-label="增加缩进" @mousedown.prevent @click="format('indent')"><IndentIncrease/></button>
              <span class="sep"></span>
              <button v-for="s in symbols" :key="s" class="icon symbol" :title="'插入 '+s" :aria-label="'插入 '+s" @mousedown.prevent @click="format('symbol:'+s)">{{s}}</button>
            </template>
          </div>
          <button v-if="markdown" class="type-control" aria-label="排版设置" @click="show('typography')">Aa</button>
          <span v-else class="editor-label">{{typeName(path)}}</span>
        </div>
        <div class="preview-title" v-if="mode==='split'">
          <i></i>实时预览<span class="jgrow"></span><span class="jmono">{{chapterCode}}</span>
          <button class="jb-icon" aria-label="展开预览" @click="changeMode('read')"><Maximize/></button>
        </div>
        </div>
        <div ref="panes" :class="['panes',mode,{spread}]" @touchstart.passive="startSwipe" @touchcancel="swipe=null" @touchend.passive="endSwipe" :key="path+'|'+docReload" :inert="busy ? '' : undefined">
          <Editor v-if="canWrite && (mode!=='read'||wasEditing)" v-show="mode!=='read'" ref="editor" :initial="text" :path="path" :markdown="markdown"
            @edit="edit" @save="save" @find="openFind" @move="move('editor',$event)"/>
          <div v-else-if="!canWrite&&!word" class="reading-view"><pre class="plain-text">{{text}}</pre></div>
          <SplitHandle v-if="mode==='split'" :ratio="split" :minimum="minSplit" @change="resizeSplit" @finish="store('split',ratio)"/>
          <div v-if="lead&&spread" class="photo-page">
            <button class="large-plate" aria-label="查看插图" @click="go(lead.path)">
              <img :src="endpoint('image',lead.path)" :alt="lead.alt||base(lead.path)" @error="failedPhoto=lead.path">
            </button>
            <button class="caption-line" @click="go(lead.path)"><small>FIG. 01</small><span class="one-line">{{lead.alt||base(lead.path)}}</span><Maximize :size="16"/></button>
          </div>
          <Reader v-if="markdown||word" :word="word?doc:undefined" v-show="mode!=='edit'" ref="reader" :html="rendered.html" :term="mode==='edit'?'':timedTerm"
            @open="followLink" @progress="readProgress=$event" @move="move('reader',$event)" @count="results" @toast="alertUser">
            <template v-if="markdown&&mode==='read'">
              <button v-if="lead&&!spread" class="mobile-plate" aria-label="查看插图" @click="go(lead.path)">
                <img :src="endpoint('image',lead.path)" :alt="lead.alt||base(lead.path)" @error="failedPhoto=lead.path"><Maximize :size="16"/>
              </button>
              <div class="chapter-top"><span>CH. {{two(chapter+1)}}</span><i></i><span class="one-line">{{project.name}}</span></div>
            </template>
          </Reader>
        </div>
        <footer class="status" :class="{'book-status':markdown&&mode==='read'}">
          <template v-if="markdown&&mode==='read'">
            <span v-if="readProgress!=null" class="page-completion" role="progressbar" aria-label="本篇阅读进度"
              :aria-valuenow="readProgress" :style="{'--read':readProgress+'%'}"></span>
            <button v-if="dirty||!canWrite" class="type-control" aria-label="排版设置" @click="show('typography')">Aa</button>
            <button class="icon" @click="sideTab('showOutline')" aria-label="打开大纲"><ListTree/></button>
            <button class="icon" @click="openFind" aria-label="查找"><Search/></button>
            <span class="jgrow"></span>
            <span class="read-percentage" aria-hidden="true" v-if="readProgress!=null">{{readProgress}}%</span>
            <button class="icon chapter-step" aria-label="上一篇" :disabled="chapter<=0||busy" @click="turn(-1)"><ChevronLeft/></button>
            <span class="jmono">{{chapterCode}}</span>
            <button class="icon chapter-step" aria-label="下一篇" :disabled="chapter>=chapters.length-1||busy" @click="turn(1)"><ChevronRight/></button>
          </template>
          <template v-else>
          <div v-if="word" class="word-mode"><Eye :size="16"/>{{doc.format==='doc'?'DOC · 正文预览':'DOCX · 只读'}}</div>
          <div v-else class="save-state" role="status" :class="{pending:dirty||!connected}">
            <CloudOff v-if="!connected"/><CloudUpload v-else-if="dirty"/><CloudCheck v-else/>
            <span>{{!connected?'读取失败':saving?'正在保存…':dirty?'未保存':canWrite?'已保存到本机':'只读'}}</span>
          </div>
          <span class="sep stats-line"></span>
          <span v-if="word" class="stats">{{doc.limited?'部分内容未显示，可导出原文件':'本机阅读'}}</span>
          <span v-else-if="!markdown" class="stats">{{text.split('\n').length}} 行</span>
          <span v-else class="stats" title="按原稿中的汉字及英文单词估算，含标记和参考文献">约 {{wordCount}} 字</span>
          <button class="footer-link paired" v-if="paired" @click="go(paired.path)" :title="paired.path"><FileIcon :file="paired" :size="16"/>查看 PDF</button>
          <div class="grow"></div>
          <template v-if="markdown && canWrite">
            <button class="icon" v-for="[key,title,icon] of actions.slice(0,2)" :key="key" :title="title" :aria-label="title" @mousedown.prevent @click="format(key)"><component :is="icon"/></button>
            <span class="sep"></span>
          </template>
          <button class="icon" v-if="markdown||(word&&headings.length)" @click="sideTab('showOutline')" aria-label="打开大纲" title="打开大纲"><ListTree/></button>
          <button class="icon" v-if="canWrite||word" @click="openFind" aria-label="查找" title="查找 (⌘/Ctrl F)"><Search/></button>
          <span class="sep"></span>
          <div class="font-size">
            <button class="icon" @click="adjust(-1)" :disabled="fontSize<=15" aria-label="减小字号"><Minus/></button>
            <button class="size-label" @click="adjust(0)" title="重置字号">{{fontSize}} px</button>
            <button class="icon" @click="adjust(1)" :disabled="fontSize>=24" aria-label="增大字号"><Plus/></button>
          </div>
          <span class="sep"></span>
          <button class="icon" @click="toggleFocus" :aria-label="focused?'退出专注':'专注模式'" :title="focused?'退出专注':'专注模式'"><component :is="focused?Minimize:Maximize"/></button>
        </template>
        </footer>
      </section>
      <Pdf v-else-if="kind==='pdf'" :key="path+'|'+docReload" ref="pdf" :path="path" :modified="doc.modified" :start="pdfPage"
        @toc="pdfOutline=$event" @update="pdfPage=$event" @outline="sideTab('showOutline')" @toast="alertUser"/>
      <template v-else-if="kind==='image' && !imgError">
        <div class="image-scroll" :key="path">
          <img :alt="fileTitle" :src="endpoint('image',path,{v:doc.modified})" :style="{width:imgZoom*100+'%'}" @error="imgError=true">
        </div>
        <footer class="pdf-controls">
          <button v-if="previous.length" class="back-to-page" @click="historyMove()"><ArrowLeft :size="16"/>返回原文</button>
          <button class="icon" @click="imgZoom=Math.max(.5,imgZoom-.25)" :disabled="imgZoom<=.5" aria-label="缩小"><ZoomOut/></button>
          <button class="zoom-value" @click="imgZoom=1">{{Math.round(imgZoom*100)}}%</button>
          <button class="icon" @click="imgZoom=Math.min(3,imgZoom+.25)" :disabled="imgZoom>=3" aria-label="放大"><ZoomIn/></button>
        </footer>
      </template>
      <div class="center-state" v-else>
        <FileQuestion :size="44"/><strong>{{base(path)}}</strong>
        <span>{{doc.reason || (kind==='oversize'?'文本超过 2 MB，请导出后查看。':'此文件暂不支持预览，可以导出后用对应的应用打开。')}}</span>
        <button class="secondary" @click="download"><Download/>导出文件 · {{size(doc.size)}}</button>
      </div>
    </template>
    <div v-else-if="noFiles" class="center-state"><FolderOpen :size="42"/><strong>{{project.name}}</strong>
      <span>当前仓库还没有可浏览的文件。</span>
      <button class="primary" @click="newDoc(false)"><FilePlus2/>新建文件</button></div>
    <div v-else-if="setupError" class="center-state"><CloudOff :size="36"/>{{setupError}}<button class="secondary" @click="init"><RotateCw/>重新连接</button></div>
    <div v-else class="center-state"><LoaderCircle class="spin"/>正在打开工作区…</div>
      </div>
    </div>
  </main>
  </template>
  <Transition name="fade"><div v-if="toast&&!modal" class="toast" role="status">
    <CircleAlert v-if="toastKind==='error'"/><Check v-else/>{{toast}}
  </div></Transition>
  <GitSync v-if="syncOpen" ref="syncPanel" :project="project" :book="book" :files="files" :current="path" @open="go($event)" :refresh-files="syncFiles" @close="syncOpen=false;loadBadges()" @state="gitState"/>
  <dialog class="dialog" ref="dialog" @cancel.prevent="hide" @click.self="hide">
    <div class="dialog-inner">
      <button class="icon close-dialog" @click="hide" aria-label="关闭" :disabled="saving"><X/></button>
      <template v-if="modal==='formats'">
        <h2>文稿格式</h2>
        <div class="format-grid">
          <button v-for="[key,title,icon] of formats" :key="key" @click="insertFormat(key)">
            <component :is="icon"/>{{title}}
          </button>
        </div>
      </template>
      <template v-if="modal==='typography'">
        <h2>排版设置</h2>
        <div class="type-row">字号<span class="jgrow"></span>
          <button class="icon" @click="adjust(-1)" :disabled="fontSize<=15" aria-label="减小字号"><Minus/></button>
          <button class="size-label" @click="adjust(0)" title="重置字号">{{fontSize}} px</button>
          <button class="icon" @click="adjust(1)" :disabled="fontSize>=24" aria-label="增大字号"><Plus/></button>
        </div>
        <div class="type-row">行距<span class="jgrow"></span>
          <Segmented :model-value="String(leading)" label="选择行距" :options="[['1.65','紧凑'],['1.9','标准'],['2.15','宽松']]" @update:model-value="setLeading(Number($event))"/>
        </div>
        <div class="type-row">插图<span class="jgrow"></span>
          <Segmented :model-value="photoLayout" label="选择插图位置" :options="[['book','书页首图'],['inline','随正文']]" @update:model-value="setPhotoLayout"/>
        </div>
        <p class="sample-type" :style="{fontSize:fontSize+'px',lineHeight:leading}">海风翻过书页，阳光慢慢移向窗台。<br>在这里，写下今天的第一行。</p>
        <div class="dialog-actions"><button class="primary" @click="hide">完成</button></div>
      </template>
      <template v-if="modal==='missing'">
        <h2>当前工作区缺少链接文件</h2>
        <p>找不到「{{missing}}」。可以搜索项目中的其他版本，或返回原文继续阅读。</p>
        <div class="dialog-actions">
          <button class="secondary" @click="hide">返回原文</button>
          <button class="primary" @click="hide();sideTab('search')"><Search/>搜索文件</button>
        </div>
      </template>
      <template v-if="modal==='git-save'">
        <h2>先保存当前改动？</h2>
        <p>「{{base(path)}}」还有未保存的内容。保存后可以查看差异、选择文件并提交。GitHub 会在你确认推送后才更新。</p>
        <div class="dialog-actions">
          <button class="secondary" @click="hide">继续编辑</button>
          <button class="primary" @click="saveForGit" :disabled="saving">保存并打开 Git</button>
        </div>
      </template>
      <template v-if="modal==='pending'">
        <h2>切换前保存修改？</h2>
        <p>「{{base(path)}}」有未保存的内容。暂存草稿只保存在此设备上，不会写入仓库。</p>
        <div class="dialog-actions"><button class="secondary" @click="hide">取消</button>
          <button class="secondary" @click="proceed(false)">暂存草稿</button><button class="primary" :disabled="saving" @click="proceed(true)">保存并继续</button>
        </div>
      </template>
      <template v-if="modal==='discard'">
        <h2>放弃当前修改？</h2>
        <p>重新加载将使用本机保存的版本，当前未保存的文字会丢失。</p>
        <div class="dialog-actions"><button class="secondary" @click="hide">取消</button><button class="primary warning" @click="reload(true)">放弃并重新加载</button></div>
      </template>
      <template v-if="modal==='conflict'">
        <h2>本机已有新版本</h2>
        <p>你的草稿还在。为避免覆盖其他修改，请先将草稿另存或导出，再重新加载本机版本。</p>
        <div class="dialog-actions">
          <button class="secondary" @click="download"><Download/>导出草稿</button>
          <button class="secondary" @click="show('discard')">重新加载</button>
          <button v-if="canWrite" class="primary" @click="newDoc(true)">另存为新文件</button>
        </div>
      </template>
      <template v-if="modal==='stale'">
        <h2>上次的草稿与本机版本不同</h2>
        <p>本机文件已更新。为避免丢失之前的修改，可以先导出旧草稿。</p>
        <pre class="backup-view">{{pendingDraft?.text}}</pre>
        <div class="dialog-actions">
          <button class="secondary" @click="downloadText(path,pendingDraft.text)">导出旧草稿</button>
          <button class="primary" @click="cache(false);hide()">使用本机版本</button>
        </div>
      </template>
      <template v-if="modal==='history'">
        <h2>保存历史</h2>
        <p v-if="!restored">工作台保留最近 20 次保存前的版本。载入后仍需手动保存。</p>
        <div v-if="historyBusy" class="empty-history"><LoaderCircle class="spin"/></div>
        <template v-else-if="restored">
          <p>{{date(restored.time)}} 保存前 · {{size(restored.size)}}</p>
          <pre class="backup-view">{{restored.text}}</pre>
          <p v-if="dirty">载入会替换当前草稿，可以在编辑区撤销。</p>
          <div class="dialog-actions"><button class="secondary" @click="restored=null">返回列表</button><button class="primary" @click="replaceDraft(restored.text)"><ArchiveRestore/>载入为草稿</button></div>
        </template>
        <div class="history-list" v-else-if="backups.length">
          <button v-for="b in backups" :key="b.id" @click="showBackup(b)"><Clock3/>{{date(b.time)}}<span>{{size(b.size)}}</span><ChevronRight/></button>
        </div>
        <div v-else class="empty-history">暂无保存记录</div>
      </template>
      <form v-if="modal==='create'||modal==='copy'" @submit.prevent="create">
        <h2>{{newCopy?'另存为新文件':'新建文件'}}</h2>
        <label>保存位置<select v-model="newDir"><option v-for="name in dirs" :key="name" :value="name">{{name || project.name+'（根目录）'}}</option></select></label>
        <label>文件名称<input ref="filenameInput" v-model="newName" placeholder="例如 README.md 或 main.py" required autocomplete="off"></label>
        <p>未填写扩展名时将创建 Markdown 文件。{{newCopy?'原文件保持不变。':''}}</p>
        <div class="dialog-actions"><button class="secondary" type="button" @click="hide">取消</button><button type="submit" class="primary" :disabled="saving">{{newCopy?'另存并打开':'创建文件'}}</button></div>
      </form>
      <template v-if="modal==='help'">
        <h2>工作台说明</h2>
        <div class="help-body">
          <h3>查看与写作</h3>
          <p>点左上角的侧栏按钮展开「文件」和「大纲」。点文件右侧的书签图标可以标记常用文稿。点上方的封面或文件名可以切换仓库。在阅读视图左右滑动或点下方箭头，按目录顺序切换 Markdown 文稿。点 Aa 调整字号、行距和插图位置。点图可看全图，按返回键回到原文。</p>
          <p>点「写作」编辑文稿。工具栏较窄时，点 Aa 左侧的「…」查看全部格式。宽屏还可以选「分栏」，左边写 Markdown，右边看排版。拖动中间的分隔条调整两栏宽度，双击恢复等宽。</p>
          <h3>阅读 Word</h3>
          <p>点 .docx 或 .doc 即可在本机阅读和查找正文。旧版 .doc 仅展示正文，.docx 支持常用标题、表格和内嵌图片。需要查看原始分页、复杂公式或批注时，请导出原文件并用 Word 或 WPS 打开。</p>
          <h3>编辑代码</h3>
          <p>点源文件直接编辑。上方工具栏可以缩进选中行、插入括号或引号，向左滑动还能找到更多常用符号。文本需为 UTF-8，最大 2 MB。</p>
          <h3>保存与备份</h3>
          <p>「保存」直接写入本机的「{{project.name}}」仓库。每次保存前会备份原文，点「更多操作 → 保存历史」可找回。草稿和历史仅保存在本机，卸载应用前请备份。</p>
          <h3>Git 同步</h3>
          <p>开始工作前，打开「Git 同步」检查并拉取远端提交。编辑后先保存，点文件名查看改动。勾选文件会纳入整个文件。可分段时，用上下箭头逐处选择「纳入提交」或「本次跳过」，再填写说明并提交。跳过的内容留在本机。</p>
          <p>「提交历史」可回看本机最近 100 次提交。确认推送会把当前分支全部待推送的提交发送到 GitHub。</p>
          <p>拉取前需要有干净的工作区。两端都更新时，工作台会先询问是否合并，出现冲突会停止。保存和同步都不会重新生成 PDF。</p>
          <h3>快捷键</h3>
          <p>⌘ / Ctrl + S 保存　·　⌘ / Ctrl + K 搜索文件<br>⌘ / Ctrl + F 查找文字　·　Esc 关闭面板</p>
        </div>
      </template>
      <p class="form-error" v-if="formError" role="alert">{{formError}}</p>
    </div>
  </dialog>
 </div>
</template>
