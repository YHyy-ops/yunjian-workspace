<script setup>
import {scenes} from './books'
defineProps({scene:String})
defineEmits(['scene'])
</script>
<template>
  <div class="jb-scene-pick" role="group" aria-label="切换书架背景">
    <span class="jb-scene-name" aria-live="polite">{{scenes[scene]}}</span>
    <div class="jb-glass">
      <button v-for="(label,key) in scenes" :key="key" class="jb-weather" :data-scene="key" :title="label" :aria-label="label"
        :aria-pressed="scene===key" @click="$emit('scene',key)"><span class="jb-sw"></span></button>
    </div>
  </div>
</template>
