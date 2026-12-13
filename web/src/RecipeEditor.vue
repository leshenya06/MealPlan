<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api, meals } from './api'
import ProductSearch from './ProductSearch.vue'
import type { Meal, Product, Recipe, RecipeInput } from './api'

type IngredientField = { key: number; productId: number; amount: string }

const props = defineProps<{ recipe: Recipe | null; products: Product[] }>()
const emit = defineEmits<{ close: []; saved: [Recipe] }>()
const dialog = ref<HTMLDialogElement | null>(null)
const name = ref(props.recipe?.name ?? '')
const selectedMeals = ref<Meal[]>([...(props.recipe?.meals ?? [])])
const instructions = ref(props.recipe?.instructions ?? '')
const ingredients = ref<IngredientField[]>(props.recipe?.ingredients.map((item, index) => ({
  key: index, productId: item.productId, amount: String(item.amount)
})) ?? [{ key: 0, productId: 0, amount: '' }])
let nextKey = ingredients.value.length
const saving = ref(false)
const error = ref('')

onMounted(() => dialog.value?.showModal())

function addIngredient() {
  ingredients.value.push({ key: nextKey++, productId: 0, amount: '' })
}

async function save() {
  error.value = ''
  if (selectedMeals.value.length === 0) {
    error.value = 'Выберите хотя бы один приём пищи.'
    return
  }

  const items = ingredients.value.map(item => ({
    productId: item.productId,
    amount: Number(item.amount.trim().replace(',', '.'))
  }))
  if (ingredients.value.some(item => !/^\d+([.,]\d{1,3})?$/.test(item.amount.trim())) ||
      items.some(item => !item.productId || item.amount <= 0 || item.amount > 100000)) {
    error.value = 'Выберите продукты и укажите положительные количества с точностью до трёх знаков.'
    return
  }
  if (new Set(items.map(item => item.productId)).size !== items.length) {
    error.value = 'Каждый ингредиент можно добавить только один раз.'
    return
  }

  const input: RecipeInput = {
    name: name.value.trim(),
    meals: selectedMeals.value,
    instructions: instructions.value.trim(),
    ingredients: items
  }
  saving.value = true
  try {
    const result = props.recipe ? await api.update(props.recipe.id, input) : await api.create(input)
    emit('saved', result)
  } catch (cause) {
    error.value = cause instanceof Error ? cause.message : 'Не удалось сохранить рецепт.'
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <dialog ref="dialog" class="dialog editor" aria-labelledby="editor-title"
          @cancel.prevent="!saving && emit('close')">
    <form class="editor-form" @submit.prevent="save">
      <header class="dialog-title">
        <h2 id="editor-title">{{ recipe ? 'Редактировать рецепт' : 'Новый рецепт' }}</h2>
        <button type="button" class="icon-button" aria-label="Закрыть" :disabled="saving"
                @click="emit('close')">×</button>
      </header>

      <fieldset :disabled="saving" class="fields">
        <label class="field">
          Название
          <input v-model="name" required maxlength="120" autofocus placeholder="Название блюда" />
        </label>

        <fieldset class="meal-fields">
          <legend>Приёмы пищи</legend>
          <label v-for="(label, value) in meals" :key="value">
            <input v-model="selectedMeals" type="checkbox" :value="value" />
            {{ label }}
          </label>
        </fieldset>

        <div class="ingredient-fields">
          <h3>Ингредиенты на одну порцию</h3>
          <div v-for="(item, index) in ingredients" :key="item.key" class="ingredient-row">
            <ProductSearch v-model="item.productId" :label="`Ингредиент ${index + 1}`"
                           :products="products.filter(product => product.id === item.productId ||
                             !ingredients.some(other => other.productId === product.id))" />
            <label class="field">
              Количество{{ products.find(product => product.id === item.productId)?.unit
                ? ', ' + products.find(product => product.id === item.productId)?.unit : '' }}
              <input v-model="item.amount" required inputmode="decimal"
                     :aria-label="`Количество ${index + 1}`" />
            </label>
            <button type="button" class="icon-button remove-ingredient"
                    :aria-label="`Убрать ингредиент ${index + 1}`"
                    :disabled="ingredients.length === 1" @click="ingredients.splice(index, 1)">×</button>
          </div>
          <button type="button" class="secondary" :disabled="ingredients.length >= products.length"
                  @click="addIngredient">+ Добавить ингредиент</button>
        </div>

        <label class="field">
          Способ приготовления
          <textarea v-model="instructions" required maxlength="5000" rows="4" />
        </label>
      </fieldset>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <footer class="dialog-actions">
        <button type="button" class="secondary" :disabled="saving" @click="emit('close')">Отмена</button>
        <button type="submit" class="primary" :disabled="saving">
          {{ saving ? 'Сохранение…' : 'Сохранить рецепт' }}
        </button>
      </footer>
    </form>
  </dialog>
</template>
