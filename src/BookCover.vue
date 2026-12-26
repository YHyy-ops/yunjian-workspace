<script setup>
import {computed} from 'vue'
import {paint,skins,two,vSize} from './books'

const props=defineProps({book:Object,mini:Boolean,spine:Boolean})
const skin=computed(()=>skins[props.book.cover])
const poster={type:'Aa',code:'</>',daily:'Yj.'}
const tags={type:['TYPOGRAPHY','VOL.02'],sound:['STEREO','33⅓'],code:['LOCAL / DEV','01']}
</script>

<template>
  <span v-if="spine" class="jb-backbone" v-size :style="paint(skin)" aria-hidden="true">
    <span class="jb-stamp">{{two(book.number)}}</span>
    <span class="jb-lettering">
      <strong :class="{long:book.repo.name.length>=6}">{{book.repo.name}}</strong>
      <span class="jb-latin">{{skin.word}}</span>
    </span>
    <span class="jb-sticker"><span v-size class="yart ytiny" :class="skin.art?'ya-'+skin.art:'yphoto'" :data-plate="skin.plate">
      <span v-if="poster[skin.art]" class="ygraphic">{{poster[skin.art]}}</span>
    </span></span>
    <span class="jb-grain"></span>
  </span>
  <span v-else class="jb-cover" v-size :class="{'jb-print':skin.art}" :style="paint(skin)" :data-skin="book.cover" aria-hidden="true">
    <span class="yart" v-size :class="skin.art?'ya-'+skin.art:'yphoto'" :data-plate="skin.plate">
      <span v-if="poster[skin.art]" class="ygraphic">{{poster[skin.art]}}</span>
      <span v-if="!mini && tags[skin.art]" class="yposter-sub"><span v-for="t in tags[skin.art]" :key="t">{{t}}</span></span>
    </span>
    <span class="jb-cap"><span>{{skin.label}}</span><span>Nº {{two(book.number)}}</span></span>
    <span class="jb-intro">
      <span class="jb-wordmark" :style="{'--size':skin.size}">{{skin.word}}</span>
      <span class="jb-imprint"><span class="one-line">{{book.repo.name}}</span><span>{{skin.foot}}</span></span>
    </span>
    <span class="jb-laminate"></span><span class="jb-hinge"></span><span class="jb-edge"></span>
    <span v-if="book.favorite" class="jb-silk"></span>
  </span>
</template>
