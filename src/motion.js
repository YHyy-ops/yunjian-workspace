import {ref,watch} from 'vue'
import {get} from './api'

const system=matchMedia('(prefers-reduced-motion: reduce)')
export const motion=ref(get('motion',true)!==false)
export function canMove(){
  return motion.value && !system.matches && !document.hidden && !!document.body?.animate
}
function reflect(){
  document.documentElement.classList.toggle('still',!motion.value || system.matches)
}
watch(motion,reflect,{immediate:true,flush:'sync'})
system.addEventListener('change',reflect)

const active=new WeakMap()
export const ease='cubic-bezier(.2,.8,.2,1)'
export function tween(el,frames,duration=210,easing=ease){
  if(!el)return
  active.get(el)?.cancel()
  if(!canMove())return
  const anim=el.animate(frames,{duration,easing})
  active.set(el,anim)
  return anim
}
export function reveal(el,x=0,y=0,duration=180){
  return tween(el,[{opacity:0,transform:'translate('+x+'px,'+y+'px)'},{opacity:1,transform:'none'}],duration)
}

// The full-size cover and the toolbar miniature are the same book. Move just
// that piece of artwork between the two live layouts. Never duplicate an editor.
export function bookmarkTransition(root){
  if(!canMove() || !root)return
  const cover=root.querySelector('.folio,.title-button .jb-slab')
  if(!cover?.offsetWidth)return
  const from=cover.getBoundingClientRect()
  const original=cover.querySelector('.jb-cover')
  return ()=>{
    const target=root.querySelector('.folio,.title-button .jb-slab')
    if(!target?.offsetWidth || target===cover || !canMove())return
    const to=target.getBoundingClientRect()
    const reading=from.width>to.width
    const face=reading?original:target.querySelector('.jb-cover')
    if(!face)return
    const large=reading?from:to, small=reading?to:from
    const moving=document.createElement('span')
    moving.className='travel-cover'
    moving.setAttribute('aria-hidden','true')
    moving.append(face.cloneNode(true))
    Object.assign(moving.style,{width:large.width+'px',height:large.height+'px',left:large.left+'px',top:large.top+'px'})
    root.append(moving)
    const delta='translate('+(small.left-large.left)+'px,'+(small.top-large.top)+'px) scale('+(small.width/large.width)+','+(small.height/large.height)+')'
    const frames=[{transform:'none'},{transform:delta}]
    const anim=tween(moving,reading?frames:frames.reverse(),265)
    const hidden=tween(target,[{opacity:0},{opacity:0,offset:.88},{opacity:1}],265)
    const cleanup=()=>{moving.remove();hidden?.cancel()}
    if(anim)anim.oncancel=anim.onfinish=cleanup
    else cleanup()
    reveal(root.querySelector(reading?'.desk-area':'.contents'),reading?8:-8,4,230)
    reveal(root.querySelector(reading?'.toolbar':'.directory-meta'),0,reading?-5:6,205)
  }
}
