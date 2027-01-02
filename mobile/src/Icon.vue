<script setup>
defineProps({ name: String })
const paths = {
  grid: "M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z",
  deck: 'M5 6V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2v1M3 10a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM3 18l5-5 4 4 3-3 6 6M16 11h.1',
  queue: 'M3 5h18M3 12h10M3 19h8m7 2V10m-4 4 4-4 4 4',
  settings: 'M3 6h5m4 0h9M3 18h9m4 0h5M3 12h12m4 0h2M12 6a2 2 0 1 1-4 0 2 2 0 0 1 4 0Zm7 6a2 2 0 1 1-4 0 2 2 0 0 1 4 0Zm-3 6a2 2 0 1 1-4 0 2 2 0 0 1 4 0Z',
  pc: 'M2 6q0-2 2-2h16q2 0 2 2v10H2zM12 16v4m-5 0h10',
  down: 'M12 4v16m-6-6 6 6 6-6',
  left: 'M20 12H4m6-6-6 6 6 6',
  right: 'M4 12h16m-6-6 6 6-6 6',
  check: 'M5 12l5 5L20 7',
  next: 'm9 6 6 6-6 6',
  refresh: 'M4 10a8 8 0 1 1 1 7M4 4v6h6',
  play: 'M7 4.5v15l12-7.5z',
  video: 'M4 5h11v14H4zM15 10l6-4v12l-6-4',
}
</script>
<template>
  <svg aria-hidden="true" viewBox="0 0 24 24" fill="none" stroke="currentColor"
       stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
    <path :d="paths[name]" />
  </svg>
</template>
