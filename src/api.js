// The Android host owns all I/O. UI state and draft keys are scoped per project.
let sequence = 0
const waiting = new Map()
window.yunjianReply = (id, value) => {
  const task = waiting.get(id)
  if (!task) return
  waiting.delete(id)
  task.cleanup()
  try {
    const reply = JSON.parse(value)
    if (reply.error) throw Object.assign(new Error(reply.error), {status: reply.status})
    task.resolve(reply.result)
  } catch (e) { task.reject(e) }
}
export function api(route, params = {}, body = {}, signal) {
  return new Promise((resolve, reject) => {
    const id = ++sequence
    const abort = () => {
      waiting.delete(id)
      reject(new DOMException('请求已取消', 'AbortError'))
    }
    if (signal?.aborted) return abort()
    signal?.addEventListener('abort', abort, {once:true})
    const cleanup = () => signal?.removeEventListener('abort', abort)
    waiting.set(id, {resolve, reject, cleanup})
    try { window.Yunjian.call(id, route, JSON.stringify({params, body})) }
    catch (e) { waiting.delete(id);cleanup();reject(Error('无法连接本机文件服务，请重新打开云笺')) }
  })
}
export function store(key, value) {
  try {
    if (value == null) localStorage.removeItem('yj:' + key)
    else localStorage.setItem('yj:' + key, JSON.stringify(value))
    return true
  } catch {return false}
}
export function get(key, alt = null) {
  try {return JSON.parse(localStorage.getItem('yj:' + key)) ?? alt} catch {return alt}
}
export function draftCount(id) {
  try {
    return Object.keys(localStorage).filter(k=>k.startsWith('draft:'+id+':')).length
  } catch { return -1 }
}
// Native deletion leaves a receipt until this WebView has erased only this project's state.
export function clearProject(id) {
  if(!/^[0-9a-f]{24}$/.test(id))return false
  try {
    for(const key of Object.keys(localStorage)){
      if(key.startsWith('yj:repo.'+id+'.')||key.startsWith('draft:'+id+':')||key==='git:message:'+id)
        localStorage.removeItem(key)
    }
    if(get('recent-project')===id)localStorage.removeItem('yj:recent-project')
    if(get('import')?.id===id)localStorage.removeItem('yj:import')
    return true
  } catch { return false }
}
export function message(error) {
  return error instanceof TypeError ? '连接中断，请检查网络后重试' : error.message
}
export const endpoint = (route, path, extra = {}) => '/api/' + route + '?' + new URLSearchParams({path,...extra})
export const base = path => path.split('/').pop()
export const dir = path => path.includes('/') ? path.slice(0, path.lastIndexOf('/')) : ''
export function label(path) {return base(path)}
export function scope(project) {
  // The id is captured once per mounted project. Delayed work cannot follow
  // a different active project after a swipe, reload, or another tab's save.
  const repo = project.id
  const ns = 'repo.' + repo + '.'
  return {
    api: (route, params, body, signal) => api(route, {...params,repo},body,signal),
    endpoint: (route, path, extra) => endpoint(route,path,{...extra,repo}),
    get(key, alt=null) {
      return get(ns+key,alt)
    },
    store(key,value) {return store(ns+key,value)},
    draftKey(path) {return 'draft:'+repo+':'+path}
  }
}
export const typeName = path => (base(path).split('.').pop() || '').toUpperCase()
export function size(bytes) {
  return bytes < 1024 ? bytes + ' B' : bytes < 1048576 ? (bytes / 1024).toFixed(1) + ' KB' : (bytes/1048576).toFixed(1) + ' MB'
}
export function date(ms) {
  return new Date(ms).toLocaleString('zh-CN',{year:'numeric',month:'2-digit',day:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit',hour12:false})
}
export const supportedImage = /\.(?:gif|png|webp|jpe?g|svg)$/i
export function routeTo(raw, current) {
  if (!raw || /^(?:[a-z][a-z\d+.-]*:|\/\/)/i.test(raw)) return null
  const [link, ...fragment] = raw.split('#')
  try {
    const anchor = decodeURIComponent(fragment.join('#'))
    if (!link) return {path:current, anchor}
    const path = link.startsWith('/') ? [] : current.split('/').slice(0, -1)
    for (const part of decodeURIComponent(link).split('/')) {
      if (!part || part === '.') continue
      if (part === '..') {
        if (!path.length) return null
        path.pop()
      } else if (part.startsWith('.') || part.includes('\\')) return null
      else path.push(part)
    }
    return {path:path.join('/'), anchor}
  } catch {return null}
}
export function downloadText(path, value) {
  return api('export',{path},{text:value}).catch(e=>window.alert(message(e)))
}
document.addEventListener('click', event => {
  const a = event.target.closest?.('a[download]')
  if (!a) return
  const url = new URL(a.href)
  if (url.origin !== location.origin || url.pathname !== '/api/download') return
  event.preventDefault()
  api('export',Object.fromEntries(url.searchParams)).catch(e=>window.alert(message(e)))
}, true)
export function shortcuts(files,paths) {
  return paths.map(path=>files.find(f=>f.path===path)).filter(Boolean)
    .map(f=>({...f,title:base(f.path).replace(/\.(md|pdf|docx?)$/i,''),badge:typeName(f.path)}))
}
export function entryFile(files) {
  return files.find(f=>/^readme(?:\.(md|markdown|txt|rst))?$/i.test(f.path))
    || files.find(f=>f.kind==='md')
    || files.find(f=>f.writable)
    || files.find(f=>f.kind==='pdf'||f.kind==='image'||f.kind==='word')
    || files[0]
}
// Older review notes sometimes include obsolete parent folders. Only resolve
// an exact, unique path suffix in this same project. Never rewrite the source.
export function resolveRecord(requested, files) {
  if(files.some(file=>file.path===requested)) return requested
  const candidates=files.filter(file=>requested.endsWith('/'+file.path))
  return candidates.length===1 ? candidates[0].path : null
}
