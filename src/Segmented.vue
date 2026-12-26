<script setup>
import {ref, watch, onMounted, onBeforeUnmount, onUpdated} from 'vue'
// Lucian #039. A single pill moves with the measured, translated labels.
const props=defineProps({modelValue:String, options:Array, label:String})
defineEmits(['update:modelValue'])
const bar=ref(), pill=ref()
let observer
function place() {
  const target=bar.value?.querySelector('[aria-pressed=true]')
  if (!target || !target.offsetWidth) return
  const style=pill.value.style
  style.width=target.offsetWidth+'px'
  style.height=target.offsetHeight+'px'
  style.transform='translate('+target.offsetLeft+'px,'+target.offsetTop+'px)'
  style.opacity='1'
}
onMounted(()=>{
  observer=new ResizeObserver(place)
  observer.observe(bar.value)
  place()
})
onUpdated(place)
watch(()=>props.modelValue,place,{flush:'post'})
onBeforeUnmount(()=>observer?.disconnect())
</script>
<template>
  <div ref="bar" class="jb-strip" role="group" :aria-label="label">
    <span class="jb-slide" ref="pill" aria-hidden="true"></span>
    <button v-for="option in options" :key="option[0]" :aria-pressed="option[0]===modelValue" :aria-label="option[1]"
      @click="$emit('update:modelValue',option[0])">
      <component v-if="option[2]" :is="option[2]"/>{{option[1]}}
    </button>
  </div>
</template>
