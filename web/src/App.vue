<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import ProductsPanel from './ProductsPanel.vue'
import RecipeEditor from './RecipeEditor.vue'
import { api, meals } from './api'
import type { Meal, Product, Recipe } from './api'

const page = ref<'recipes' | 'products'>('recipes')
const recipes = ref<Recipe[]>([])
const products = ref<Product[]>([])
const loading = ref(true)
const error = ref('')
const notice = ref('')
const nameFilter = ref('')
const ingredientFilter = ref('')
const mealFilter = ref<Meal | ''>('')
const editorOpen = ref(false)
const editing = ref<Recipe | null>(null)
const recipeToDelete = ref<Recipe | null>(null)
const deleteDialog = ref<HTMLDialogElement | null>(null)
const deleting = ref(false)
const deleteError = ref('')

const productById = computed(() => new Map(products.value.map(product => [product.id, product])))
const filteredRecipes = computed(() => {
  const name = normalized(nameFilter.value)
  const ingredient = normalized(ingredientFilter.value)
  return recipes.value
    .filter(recipe => !mealFilter.value || recipe.meals.includes(mealFilter.value))
    .filter(recipe => !name || normalized(recipe.name).includes(name))
    .filter(recipe => !ingredient || recipe.ingredients.some(item =>
      normalized(productById.value.get(item.productId)?.name ?? '').includes(ingredient)))
    .sort((left, right) => left.name.localeCompare(right.name, 'ru'))
})
const hasFilters = computed(() => !!(nameFilter.value || ingredientFilter.value || mealFilter.value))

function normalized(value: string) {
  return value.trim().toLocaleLowerCase('ru').replaceAll('ё', 'е')
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [catalog, allRecipes] = await Promise.all([api.products(), api.recipes()])
    products.value = catalog
    recipes.value = allRecipes
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : 'Не удалось загрузить каталог.'
  } finally {
    loading.value = false
  }
}

function resetFilters() {
  nameFilter.value = ''
  ingredientFilter.value = ''
  mealFilter.value = ''
}

function openEditor(recipe: Recipe | null) {
  editing.value = recipe
  notice.value = ''
  editorOpen.value = true
}

function saveRecipe(recipe: Recipe) {
  const exists = recipes.value.some(item => item.id === recipe.id)
  recipes.value = exists ? recipes.value.map(item => item.id === recipe.id ? recipe : item)
    : [...recipes.value, recipe]
  notice.value = exists ? 'Изменения сохранены.' : 'Рецепт добавлен.'
  editorOpen.value = false
}

function askDelete(recipe: Recipe) {
  recipeToDelete.value = recipe
  deleteError.value = ''
  notice.value = ''
  deleteDialog.value?.showModal()
}

function closeDelete() {
  if (deleting.value) return
  deleteDialog.value?.close()
  recipeToDelete.value = null
}

async function deleteRecipe() {
  const recipe = recipeToDelete.value
  if (!recipe || deleting.value) return
  deleting.value = true
  deleteError.value = ''
  try {
    await api.remove(recipe.id)
    recipes.value = recipes.value.filter(item => item.id !== recipe.id)
    notice.value = 'Рецепт удалён.'
    deleteDialog.value?.close()
    recipeToDelete.value = null
  } catch (cause) {
    deleteError.value = cause instanceof Error ? cause.message : 'Не удалось удалить рецепт.'
  } finally {
    deleting.value = false
  }
}

onMounted(load)
</script>

<template>
  <header class="topbar">
    <div class="shell topbar-inner">
      <span class="brand">План питания</span>
      <span class="workspace-label">Администрирование</span>
    </div>
  </header>

  <main class="shell content">
    <nav class="catalog-tabs" aria-label="Разделы каталога">
      <button class="secondary" :aria-current="page === 'recipes' ? 'page' : undefined"
              @click="page = 'recipes'">Рецепты</button>
      <button class="secondary" :aria-current="page === 'products' ? 'page' : undefined"
              @click="page = 'products'">Ингредиенты</button>
    </nav>
    <p v-if="page === 'products' && error" class="error" role="alert">{{ error }}</p>
    <ProductsPanel v-if="page === 'products'" :products="products" :recipes="recipes" @changed="load" />
    <template v-else>
    <div class="page-heading">
      <h1>Каталог рецептов</h1>
      <button class="primary" :disabled="loading || !products.length" @click="openEditor(null)">
        + Добавить рецепт
      </button>
    </div>

    <section class="catalog" aria-label="Рецепты">
      <div class="filters">
        <label class="field">
          Название
          <input v-model="nameFilter" type="search" placeholder="Найти блюдо" />
        </label>
        <label class="field">
          Ингредиент
          <input v-model="ingredientFilter" type="search" placeholder="Например, картофель" />
        </label>
        <div class="field">
          <label for="meal-filter">Приём пищи</label>
          <select id="meal-filter" v-model="mealFilter">
            <option value="">Все приёмы пищи</option>
            <option v-for="(label, value) in meals" :key="value" :value="value">{{ label }}</option>
          </select>
        </div>
        <button type="button" class="secondary reset" :disabled="!hasFilters" @click="resetFilters">
          Сбросить
        </button>
      </div>

      <div class="catalog-status">
        <span>{{ loading ? 'Загрузка рецептов…' : `Рецептов: ${filteredRecipes.length} из ${recipes.length}` }}</span>
        <span v-if="notice" class="notice" role="status">{{ notice }}</span>
      </div>

      <div v-if="error" class="empty">
        <p class="error" role="alert">Каталог недоступен. {{ error }}</p>
        <button class="secondary" @click="load">Повторить загрузку</button>
      </div>
      <div v-else-if="!loading && !filteredRecipes.length" class="empty">
        {{ hasFilters ? 'По этим условиям рецептов нет.' : 'В каталоге пока нет рецептов.' }}
      </div>
      <div v-else-if="!loading" class="table-wrap">
        <table role="table" aria-label="Список рецептов">
          <thead role="rowgroup">
            <tr role="row">
              <th role="columnheader">Название</th><th role="columnheader">Приёмы пищи</th>
              <th role="columnheader">Ингредиенты</th><th role="columnheader">Действия</th>
            </tr>
          </thead>
          <tbody role="rowgroup">
            <tr v-for="recipe in filteredRecipes" :key="recipe.id" role="row">
              <td role="cell" class="recipe-name">
                <button class="text-button name-button" @click="openEditor(recipe)">{{ recipe.name }}</button>
              </td>
              <td role="cell"><span v-for="meal in recipe.meals" :key="meal" class="meal-badge">{{ meals[meal] }}</span></td>
              <td role="cell" class="ingredient-summary">
                {{ recipe.ingredients.map(item => productById.get(item.productId)?.name).filter(Boolean).join(', ') }}
              </td>
              <td role="cell" class="row-actions">
                <button class="text-button" @click="openEditor(recipe)">Править</button>
                <button class="text-button danger-text" @click="askDelete(recipe)">Удалить</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
    </template>
  </main>

  <RecipeEditor v-if="editorOpen" :recipe="editing" :products="products"
                @close="editorOpen = false" @saved="saveRecipe" />

  <dialog ref="deleteDialog" class="dialog delete-dialog" aria-labelledby="delete-title"
          @cancel.prevent="closeDelete">
    <h2 id="delete-title">Удалить рецепт?</h2>
    <p>«{{ recipeToDelete?.name }}» будет удалён из каталога.</p>
    <p v-if="deleteError" class="error" role="alert">{{ deleteError }}</p>
    <div class="dialog-actions">
      <button class="secondary" autofocus :disabled="deleting" @click="closeDelete">Отмена</button>
      <button class="danger" :disabled="deleting" @click="deleteRecipe">
        {{ deleting ? 'Удаление…' : 'Удалить рецепт' }}
      </button>
    </div>
  </dialog>
</template>
