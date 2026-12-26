import {reactive} from 'vue'
import {scope} from './api'

export const scenes = {sun:'窗边日光', aura:'流动彩光', sky:'海湾晴空'}
export const two = n => String(n).padStart(2,'0')
export const skins = [
  {name:'海岸慢车',word:'COAST', label:'PHOTO JOURNAL', foot:'NICE — MENTON', ac:'#b9e1ff',ink:'#183876', plate:0, size:24.4},
  {name:'版式研究',word:'TYPE', label:'TYPE STUDIES', foot:'WEIGHT & SPACE', ac:'#ffa6d4',ink:'#39102d', art:'type', size:28},
  {name:'光与空间',word:'FORMA', label:'ARCHITECTURE', foot:'LIGHT & FORM', ac:'#fe582b',ink:'#221813', plate:3, size:23},
  {name:'声音采集',word:'ECHO', label:'FIELD RECORDINGS', foot:'FIELD NOTES', ac:'#9d87ff',ink:'#21164b',art:'sound', size:27},
  {name:'开发手记',word:'BUILD', label:'DEV NOTES', foot:'LOCAL FIRST', ac:'#d9ff63',ink:'#102006',art:'code', size:26},
  {name:'车窗之外',word:'FRAME', label:'PHOTO ESSAYS', foot:'BY THE WINDOW', ac:'#3479f4',ink:'#fff',plate:1, size:23},
  {name:'随手记',word:'DAILY', label:'DAILY NOTES', foot:'LITTLE THINGS', ac:'#ffbf38',ink:'#251a0e',art:'daily', size:26},
  {name:'潮汐档案',word:'TIDES', label:'OCEAN STUDIES', foot:'THE BLUE HOUR', ac:'#86e4da',ink:'#042b32',plate:2, size:25},
]
export function paint(skin) {
  return {'--ac':skin.ac, '--ac-ink':skin.ink}
}
export function createBooks(repos) {
  const order=[0,3,6,2,4,5,1,7]
  const used=skins.map(()=>0)
  // Allocate only after counting existing choices. GitHub cloning and new
  // local projects can both put the incoming repository first in the list.
  const entries=repos.map(repo=>{
    const {get,store}=scope(repo)
    const index=get('cover')
    const cover=Number.isInteger(index)&&skins[index]?index:null
    if(cover!==null)used[cover]++
    return {repo,get,store,cover}
  })
  return entries.map(({repo,get,store,cover},index)=>{
    if(cover===null){
      cover=order.reduce((best,i)=>used[i]<used[best]?i:best)
      used[cover]++
      store('cover',cover)
    }
    return reactive({
      repo, number:index+1, cover, favorite:!!get('favorite'), last:get('last',''),
      resumeReading:get('last-view')==='read'||get('last-read-only',false),
      rememberView(mode) {
        this.resumeReading=mode==='read'
        store('last-view',mode)
      },
      visited:get('visited',0), count:null, changes:null,
      set(key, value) {
        if (store(key,value)) {this[key]=value;return true}
        return false
      }
    })
  })
}
export function timeAgo(time) {
  if (!time) return ''
  const diff = Date.now()-time
  if (diff<60000) return '刚刚'
  if (diff<3600000) return Math.floor(diff/60000)+' 分钟前'
  if (diff<86400000) return Math.floor(diff/3600000)+' 小时前'
  if (diff<172800000) return '昨天'
  return new Date(time).toLocaleDateString('zh-CN',{month:'short',day:'numeric'})
}

// Chromium 95–104 lacks container units. Derive sizes from the actual cover,
// including the small versions used by the document toolbar.
let sizes
if (!CSS.supports('width','1cqw')) sizes=new ResizeObserver(records=>{
  for(const {target,contentRect:r} of records) {
    target.style.setProperty('--cw',r.width/100+'px')
    target.style.setProperty('--ch',r.height/100+'px')
  }
})
export const vSize={mounted:el=>sizes?.observe(el),unmounted:el=>sizes?.unobserve(el)}
