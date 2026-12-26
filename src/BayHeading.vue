<script setup>
defineProps({title:String,kicker:String,icon:[Object,Function],owner:String})
</script>
<template>
  <header class="bay-heading">
    <i class="bay-coast" aria-hidden="true"></i>
    <span class="bay-seal" aria-hidden="true">
      <span v-if="owner" class="account-initial">{{owner.slice(0,1).toUpperCase()}}</span>
      <component v-else-if="icon" :is="icon"/>
      <img v-else src="/logo.svg" alt="">
    </span>
    <span class="bay-titles">
      <small>{{kicker}}</small>
      <h2 :title="title">{{title}}</h2>
    </span>
  </header>
</template>
