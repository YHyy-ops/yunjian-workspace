<script setup>
// A small, deterministic vector panorama. No remote assets or animation loop.
let seed=148163
const random=()=>((seed=Math.imul(1664525,seed)+1013904223>>>0)/4294967296)
const stars=Array.from({length:155},()=>({x:260+random()*930,y:random()*136,r:random()**3*1.05+.32,a:random()*.7+.25}))
const ripples=Array.from({length:157},(_,i)=>{
  const y=184+random()*82, x=(i<68?895+(random()-.5)*(y-154)*1.22:620+random()*490)
  return {x,y,w:random()*24+2,h:random()*1.3+.38,c:i<68?'#ffdfbb':i%3?'#b8c6ff':'#3a4997',a:random()*(i<68?.84:.44)}
})
function ridge(points,rough=2,step=3){
  let d=''
  for(let i=1;i<points.length;i++){
    const [x,y]=points[i-1],[xx,yy]=points[i]
    for(let at=x;at<xx;at+=step)
      d+=(d?'L':'M')+at+','+Math.round(y+(yy-y)*(at-x)/(xx-x)+random()*rough)
  }
  return d+'L1200 279 H0 Z'
}
const ranges=[
  ridge([[0,182],[430,145],[546,98],[602,122],[634,110],[690,127],[726,99],[746,107],[786,76],[815,104],[830,99],[862,128],[900,117],[927,124],[963,95],[993,114],[1089,90],[1138,108],[1200,80]],4),
  ridge([[0,183],[460,140],[520,108],[575,122],[596,98],[615,104],[670,59],[691,81],[714,90],[720,100],[732,100],[750,118],[787,129],[803,140],[856,165],[894,149],[939,138],[978,110],[989,114],[1033,78],[1044,86],[1082,52],[1101,70],[1121,64],[1142,85],[1187,104],[1200,120]],3),
  ridge([[0,173],[506,139],[549,110],[575,122],[613,143],[637,137],[684,161],[743,153],[815,177],[867,166],[903,173],[960,155],[995,158],[1043,134],[1090,148],[1170,89],[1200,98]],3,2),
  ridge([[0,175],[537,125],[627,170],[689,176],[758,185],[885,194],[955,181],[1033,174],[1137,138],[1200,101]],6,2)
]
function group(x1,x2,y1,y2,n,max){
  return Array.from({length:n},()=>{
    const t=random(),x=x1+(x2-x1)*t, y=y1+t*(y2-y1)+random()*7
    const h=4+max*random()**2*(1-t*.83)
    return `translate(${x.toFixed(1)} ${y.toFixed(1)}) scale(${(h*(random()*.36+.76)/80).toFixed(2)} ${(h/80).toFixed(2)})`
  })
}
const trees=[...group(455,755,177,219,156,109),...group(1210,997,184,240,115,131)]
const farTrees=[...group(520,793,163,195,95,26),...group(1200,962,150,194,132,40)]
</script>
<template>
<svg class="panorama" viewBox="0 0 1200 264" preserveAspectRatio="xMaxYMid slice" xmlns="http://www.w3.org/2000/svg" aria-hidden="true">
 <defs>
  <linearGradient id="sky" x2=".05" y2="1">
   <stop stop-color="#35489f"/><stop offset=".34" stop-color="#697cda"/><stop offset=".55" stop-color="#ba9ddd"/><stop offset=".73" stop-color="#ffc8a6"/><stop offset="1" stop-color="#fcceb5"/>
  </linearGradient>
  <linearGradient id="night"><stop stop-color="#141c43"/><stop offset=".26" stop-color="#1d2b60" stop-opacity=".98"/><stop offset=".46" stop-color="#1f346e" stop-opacity=".78"/><stop offset=".72" stop-color="#293775" stop-opacity="0"/></linearGradient>
  <radialGradient id="sunset"><stop stop-color="#fff2bf" stop-opacity=".93"/><stop offset=".42" stop-color="#ffc9a7" stop-opacity=".76"/><stop offset="1" stop-color="#ffacb1" stop-opacity="0"/></radialGradient>
  <radialGradient id="halo"><stop stop-color="#fff6cc" stop-opacity=".65"/><stop offset="1" stop-color="#fff4cf" stop-opacity="0"/></radialGradient>
  <linearGradient id="mist" x2="0" y2="1"><stop stop-color="#455bac"/><stop offset=".45" stop-color="#7789d5"/><stop offset="1" stop-color="#9d88ce"/></linearGradient>
  <linearGradient id="lake" x2="0" y2="1"><stop stop-color="#dac1dc"/><stop offset=".18" stop-color="#a6a7e8"/><stop offset="1" stop-color="#4d65c1"/></linearGradient>
  <linearGradient id="beam" x2="0" y2="1"><stop stop-color="#ffe0ab"/><stop offset="1" stop-color="#ffe7bb" stop-opacity="0"/></linearGradient>
  <linearGradient id="streak"><stop stop-color="#fff" stop-opacity="0"/><stop offset="1" stop-color="#fff" stop-opacity=".94"/></linearGradient>
  <path id="fir" d="M0 -82L-4 -65 -1 -66 -7 -55 -4 -56 -10 -43 -6 -45 -13 -33 -8 -35 -16 -20 -10 -22 -19 -9 -2 -13 -1 0H1L2 -13 18 -9 11 -21 15 -20 8 -35 13 -33 6 -45 10 -43 4 -56 7 -55 1 -66 4 -65Z"/>
  <path id="star" d="M0 -5L.8 -1 5 0 .8 1 0 5 -.8 1 -5 0 -.8 -1Z"/>
 </defs>
 <path fill="url(#sky)" d="M0 0H1200V264H0z"/>
 <ellipse cx="896" cy="147" rx="256" ry="144" fill="url(#sunset)"/>
 <g fill="white">
   <circle v-for="(s,i) in stars" :key="i" :cx="s.x" :cy="s.y" :r="s.r" :opacity="s.a"/>
   <use href="#star" x="555" y="53"/><use href="#star" x="788" y="26"/><use href="#star" x="1013" y="48"/>
   <use href="#star" x="1148" y="36"/><use href="#star" x="727" y="63"/>
 </g>
 <path stroke="url(#streak)" stroke-width="1.2" d="M806 6L709 41M1149 0l-52 19" transform="translate(1450 0) scale(-1 1)" opacity=".8"/>
 <circle cx="895" cy="96" r="82" fill="url(#halo)"/>
 <circle cx="895" cy="96" r="32" fill="#fff6da"/>
 <g fill="#ffdfcb" opacity=".6">
   <path d="m776 113 50-3 35 1 39 2zM852 121l45-3 52 1-36 2zM935 90l57-4 43 1 27 2zM530 89l25-2 18-3 44 1 27 3z"/>
   <path d="m673 70 26-3 40 1 12 1zM948 75l18-1 15 1z"/>
 </g>
 <path :d="ranges[0]" fill="#af88bb" opacity=".84"/>
 <path d="M743 139l43-63-10 39 28-9-12 23-33 22z" fill="#9a83bf"/>
 <path :d="ranges[1]" fill="url(#mist)"/>
 <g fill="#c6bbe8">
   <path d="M670 60l-16 39 9-7-13 29 29-29 9 9-4-14 21 14 27 17 18 3-18-18-10-1-7-10-24-9Z"/>
   <path d="M1082 53l-37 34-11-7-35 28 22-10-9 11 23-16-5 17 19-14-7 15 23-25-4 15 12-10z"/>
 </g>
 <path fill="#f2c6d6" d="m670 60 15 18 18 12-13-5-7 4zm412-7-25 26 6 1-16 11 18-6 8-12zm-49 27-21 18 21-11z"/>
 <path fill="#4859ab" d="m670 60-37 49-32 17-37 48h169l-43-38-14-21-29 24-2-16 11-25-11 4zM1083 53l19 21 18-8 23 20 42 21 15 24v57h-211l62-51 28-42 9-3-8-12z"/>
 <path :d="ranges[2]" fill="#425aa8"/>
 <path :d="ranges[3]" fill="#314989"/>
 <path d="M480 183H1200v90H480Z" fill="url(#lake)"/>
 <path d="m888 183h18l30 81h-84z" opacity=".3" fill="url(#beam)"/>
 <g><rect v-for="(r,i) in ripples" :key="i" :x="r.x" :y="r.y" :width="r.w" :height="r.h" :opacity="r.a" :fill="r.c" rx="1"/></g>
 <g fill="#2d4587"><use v-for="(tr,i) in farTrees" :key="i" href="#fir" :transform="tr"/>
   <path d="M440 182L560 154 630 175 737 181 792 191 832 197H440zm760-30-104 16-61 15-53 4-43 10 261 3z"/>
 </g>
 <g fill="#1e3267"><path d="m1200 172-82 9-35 8-54 18-58 6 229 7zM478 153l88 16 40 13 105 13 75 12 28 7-315 2z"/></g>
 <path fill="#131f48" d="M0 154h436l99 12 74 17 47 11 71 11 36 11 52 8 22 7 19 3 12 8 18 2 17 9 19 11H0zM1200 165l-59 28-26 5-54 21-33 9-30 8-24 12-53 16h279z"/>
 <g fill="#15244e"><use v-for="(tr,i) in trees" :key="i" href="#fir" :transform="tr"/></g>
 <g transform="translate(769 219)">
  <path d="m-18-1v-18h34L29-9V3z" fill="#2b2e55"/>
  <path fill="#121c40" d="M-26-10l13-14h27l18 15-19-3-11-9-10 10zM-5-8L9-21l13 12V2h-27z"/>
  <path d="M-23-10l11-13h26l17 14-21-12L-2-10z" fill="#7b83b5"/>
  <path d="M-17-15v-12h4v9z" fill="#15244e"/>
  <path fill="#ffce83" d="M-17-8h5v5h-5zM1-9h5v7H1zM8-9h4v7H8zm6 0h4v7h-4zM8-15h4v4H8z"/>
  <circle fill="url(#halo)" opacity=".32" cx="7" cy="-7" r="22"/>
  <path d="M-16-27q-7-4-2-9t-10-13" stroke="#d6d4ff" stroke-width="1.4" fill="none" opacity=".42"/>
 </g>
 <g fill="#101d40"><use href="#fir" transform="translate(1150 259) scale(2.65)"/><use href="#fir" transform="translate(1087 267) scale(1.82)"/><use href="#fir" transform="translate(627 243) scale(1.7)"/><use href="#fir" transform="translate(729 223) scale(.83)"/><use href="#fir" transform="translate(802 229) scale(.44)"/></g>
 <g stroke="#343b6a" stroke-linecap="round" fill="none" stroke-width="1.55"><path d="M832 75q5 0 8 4 2-6 7-7M850 64q4 0 6 3 2-5 6-5M846 90q3 0 5 3 1-4 5-5"/></g>
 <path fill="url(#night)" d="M0 0H1200V264H0Z"/>
</svg>
</template>
