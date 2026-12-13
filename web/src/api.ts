import { authorizedFetch } from './account'

export const meals = {
  breakfast: 'Завтрак',
  lunch: 'Обед',
  snack: 'Полдник',
  dinner: 'Ужин'
} as const

export type Meal = keyof typeof meals
export type Product = { id: number; name: string; unit: string }
export type Ingredient = { productId: number; amount: number }
export type RecipeInput = { name: string; meals: Meal[]; ingredients: Ingredient[]; instructions: string }
export type Recipe = RecipeInput & { id: number }

async function request<T>(path: string, method = 'GET', body?: RecipeInput | Omit<Product, 'id'>): Promise<T> {
  const response = await authorizedFetch('/api' + path, {
    method,
    headers: body ? { 'Content-Type': 'application/json' } : {},
    body: body && JSON.stringify(body)
  })
  if (!response.ok) {
    const problem = await response.json().catch(() => null)
    throw new Error(problem?.title ?? `Ошибка сервера (${response.status}).`)
  }
  return response.status === 204 ? undefined as T : response.json()
}

export const api = {
  createProduct: (product: Omit<Product, 'id'>) => request<Product>('/products', 'POST', product),
  updateProduct: (id: number, product: Omit<Product, 'id'>) => request<Product>(`/products/${id}`, 'PUT', product),
  removeProduct: (id: number) => request<void>(`/products/${id}`, 'DELETE'),
  products: () => request<Product[]>('/products'),
  recipes: () => request<Recipe[]>('/recipes'),
  create: (recipe: RecipeInput) => request<Recipe>('/recipes', 'POST', recipe),
  update: (id: number, recipe: RecipeInput) => request<Recipe>(`/recipes/${id}`, 'PUT', recipe),
  remove: (id: number) => request<void>(`/recipes/${id}`, 'DELETE')
}
