<script setup>
import {Star} from 'lucide-vue-next'

const props=defineProps({book:Object})
const emit=defineEmits(['error'])
// Lucian #012. A tiny burst marks the same state as the ribbon on the cover.
function flip(e){
  const el=e.currentTarget
  if(!props.book.set('favorite',!props.book.favorite)) return emit('error','无法保存收藏，请检查本机存储空间')
  if(matchMedia('(prefers-reduced-motion: reduce)').matches) return
  el.querySelector('svg')?.animate([{transform:'scale(.75)'},{transform:'scale(1.17)'},{transform:'scale(1)'}],300)
  if(!props.book.favorite) return
  const colors=['#ffc14d','#ff6b6b','#8b6cff','#17b097','#ffc14d','#ff6b6b','#3d8bff','#ff9f5a']
  colors.forEach((color,i)=>{
    const dot=document.createElement('i')
    dot.className='jb-speck'
    dot.style.background=color
    el.append(dot)
    const dir='rotate('+i*45+'deg) '
    const fx=dot.animate([{opacity:.96,transform:dir+'translateY(-10px) scale(.6)'},{opacity:0,transform:dir+'translateY(-26px) rotate(160deg)'}],560)
    fx.onfinish=fx.oncancel=()=>dot.remove()
  })
}
</script>
<template>
  <button class="jb-icon jb-fav" :aria-pressed="book.favorite" :aria-label="book.favorite?'取消收藏':'收藏仓库'" @click="flip"><Star/></button>
</template>
