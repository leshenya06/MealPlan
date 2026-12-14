<script setup lang="ts">
import { computed, ref } from 'vue'
import { api } from './api'
import type { Product, Recipe } from './api'

const props = defineProps<{ products: Product[]; recipes: Recipe[] }>()
const emit = defineEmits<{ changed: [] }>()
const query = ref('')
const editing = ref<Product | null>(null)
const showEditor = ref(false)
const dialog = ref<HTMLDialogElement | null>(null)
const name = ref('')
const unit = ref('г')
const busy = ref(false)
const error = ref('')
const notice = ref('')
const filtered = computed(() => {
  const value = query.value.trim().toLocaleLowerCase('ru').replaceAll('ё', 'е')
  return props.products.filter(product =>
    product.name.toLocaleLowerCase('ru').replaceAll('ё', 'е').includes(value))
    .sort((a, b) => a.name.localeCompare(b.name, 'ru'))
})
function open(product: Product | null) {
  editing.value = product
  name.value = product?.name ?? ''
  unit.value = product?.unit ?? 'г'
  error.value = ''
  notice.value = ''
  showEditor.value = true
  dialog.value?.showModal()
}
function close() {
  if (busy.value) return
  dialog.value?.close()
  showEditor.value = false
}
async function save() {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const input = { name: name.value.trim(), unit: unit.value }
    if (editing.value) await api.updateProduct(editing.value.id, input)
    else await api.createProduct(input)
    dialog.value?.close()
    showEditor.value = false
    notice.value = 'Ингредиент сохранён.'
    emit('changed')
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : 'Не удалось сохранить ингредиент.'
  } finally { busy.value = false }
}
async function remove(product: Product) {
  if (!window.confirm(`Удалить ингредиент «${product.name}»?`)) return
  busy.value = true
  error.value = ''
  notice.value = ''
  try {
    await api.removeProduct(product.id)
    notice.value = 'Ингредиент удалён.'
    emit('changed')
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : 'Не удалось удалить ингредиент.'
  } finally { busy.value = false }
}
const used = computed(() => !!editing.value && props.recipes.some(recipe =>
  recipe.ingredients.some(item => item.productId === editing.value?.id)))
</script>

<template>
  <div class="page-heading">
    <h1>Ингредиенты</h1>
    <button class="primary" :disabled="busy" @click="open(null)">+ Добавить ингредиент</button>
  </div>
  <section class="catalog" aria-label="Каталог ингредиентов">
    <div class="product-filter">
      <label class="field">Поиск ингредиентов
        <input v-model="query" type="search" placeholder="Название ингредиента" />
      </label>
    </div>
    <div class="catalog-status">
      <span>Ингредиентов: {{ filtered.length }}</span>
      <span v-if="notice" role="status" class="notice">{{ notice }}</span>
    </div>
    <p v-if="error && !showEditor" role="alert" class="error product-filter">{{ error }}</p>
    <div class="table-wrap">
      <table role="table" aria-label="Список ингредиентов">
        <thead role="rowgroup">
          <tr role="row">
            <th role="columnheader">Название</th><th role="columnheader">Единица измерения</th>
            <th role="columnheader">Действия</th>
          </tr>
        </thead>
        <tbody role="rowgroup">
          <tr v-for="product in filtered" :key="product.id" role="row">
            <td role="cell">{{ product.name }}</td><td role="cell">{{ product.unit }}</td>
            <td role="cell" class="row-actions">
              <button class="text-button" :disabled="busy" @click="open(product)">Править</button>
              <button class="text-button danger-text" :disabled="busy" @click="remove(product)">Удалить</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p v-if="!filtered.length" class="empty">Ингредиенты не найдены.</p>
  </section>
  <dialog ref="dialog" class="dialog" aria-labelledby="product-editor-title" @cancel.prevent="close">
    <form @submit.prevent="save">
      <h2 id="product-editor-title">{{ editing ? 'Редактировать ингредиент' : 'Новый ингредиент' }}</h2>
      <fieldset :disabled="busy" class="fields product-filter">
        <label class="field">Название
          <input v-model="name" required maxlength="120" autofocus />
        </label>
        <label class="field">Единица измерения
          <select v-model="unit" :disabled="used">
            <option>г</option><option>мл</option><option>шт.</option>
          </select>
        </label>
        <p v-if="used">Единица измерения используется в рецептах.</p>
      </fieldset>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <div class="dialog-actions">
        <button type="button" class="secondary" :disabled="busy" @click="close">Отмена</button>
        <button type="submit" class="primary" :disabled="busy">Сохранить</button>
      </div>
    </form>
  </dialog>
</template>
