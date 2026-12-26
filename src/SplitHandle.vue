<script setup>
import {GripVertical} from 'lucide-vue-next'
// Lucian #101. Use the local pane width, even in Android split-screen.
const props=defineProps({ratio:Number,minimum:Number})
const emit=defineEmits(['change','finish'])
let drag
function start(e) {
  if(!e.isPrimary||e.button!==0)return
  e.preventDefault()
  drag={id:e.pointerId,box:e.currentTarget.parentElement.getBoundingClientRect()}
  e.currentTarget.setPointerCapture(e.pointerId)
}
function move(e) {
  if(drag?.id!==e.pointerId)return
  emit('change',100*(e.clientX-drag.box.left)/drag.box.width)
}
function finish(e) {
  if(drag?.id!==e.pointerId)return
  drag=null
  emit('finish')
}
function adjust(value) {
  emit('change',value)
  emit('finish')
}
</script>
<template>
  <div class="split-handle" role="separator" tabindex="0" aria-orientation="vertical"
    aria-label="调整分栏宽度" :aria-valuemin="Math.round(minimum)" :aria-valuemax="Math.round(100-minimum)" :aria-valuenow="Math.round(ratio)"
    title="拖动调整分栏，双击恢复等宽" @pointerdown="start" @pointermove="move"
    @pointerup="finish" @lostpointercapture="finish" @pointercancel="finish"
    @dblclick="adjust(50)" @keydown.left.prevent="adjust(ratio-3)" @keydown.right.prevent="adjust(ratio+3)"
    @keydown.home.prevent="adjust(32)" @keydown.end.prevent="adjust(68)" @keydown.enter.prevent="adjust(50)">
    <span><GripVertical :size="15"/></span>
  </div>
</template>
