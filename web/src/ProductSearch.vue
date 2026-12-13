<script setup lang="ts">
import { computed, ref, useId } from 'vue'
import type { Product } from './api'

const props = defineProps<{ modelValue: number; products: Product[]; label: string }>()
const emit = defineEmits<{ 'update:modelValue': [number] }>()
const id = useId()
const query = ref('')
const open = ref(false)
const active = ref(-1)
const selected = computed(() => props.products.find(product => product.id === props.modelValue))
const options = computed(() => {
  const value = query.value.trim().toLocaleLowerCase('ru').replaceAll('ё', 'е')
  if (!value) return []
  return props.products.filter(product =>
    product.name.toLocaleLowerCase('ru').replaceAll('ё', 'е').includes(value)).slice(0, 10)
})
function input(event: Event) {
  query.value = (event.target as HTMLInputElement).value
  emit('update:modelValue', 0)
  open.value = true
  active.value = -1
}
function choose(product: Product) {
  emit('update:modelValue', product.id)
  query.value = ''
  open.value = false
}
function move(direction: number) {
  if (!query.value.trim()) return
  open.value = true
  const length = options.value.length
  if (length) active.value = (active.value + direction + length) % length
}
function enter(event: KeyboardEvent) {
  event.preventDefault()
  const product = options.value[active.value]
  if (open.value && product) choose(product)
}
</script>

<template>
  <div class="field product-search">
    <label :for="id">{{ label }}</label>
    <input :id="id" :value="selected?.name ?? query" role="combobox" autocomplete="off"
           placeholder="Начните вводить название" :aria-expanded="open && !!query.trim()"
           :aria-controls="id + '-options'" aria-autocomplete="list"
           :aria-activedescendant="active >= 0 && open ? id + '-option-' + active : undefined"
           required @input="input" @focus="open = !!query.trim()" @blur="open = false"
           @keydown.down.prevent="move(1)" @keydown.up.prevent="move(-1)"
           @keydown.enter="enter" @keydown.esc.stop.prevent="open = false" />
    <div v-if="open && query.trim()" class="product-options" :id="id + '-options'" role="listbox"
         :aria-label="label + ': варианты'">
      <div v-if="!options.length" class="no-options">Ингредиенты не найдены</div>
      <button v-for="(product, index) in options" :id="id + '-option-' + index" :key="product.id"
              type="button" role="option" :aria-selected="active === index"
              @mousedown.prevent @click="choose(product)">
        {{ product.name }} · {{ product.unit }}
      </button>
    </div>
  </div>
</template>
