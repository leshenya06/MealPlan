<script setup lang="ts">
import { onMounted, onUnmounted, ref } from 'vue'
import App from './App.vue'
import { accountApi, refreshSession } from './account'
import type { Profile } from './account'

const profile = ref<Profile | null>(null)
const checking = ref(true)
const panel = ref(false)
const mode = ref<'profile' | 'create' | 'delete'>('profile')
const login = ref('')
const displayName = ref('')
const password = ref('')
const newPassword = ref('')
const busy = ref(false)
const error = ref('')
const notice = ref('')

async function perform(action: () => Promise<void>) {
  busy.value = true
  error.value = ''
  notice.value = ''
  try { await action() }
  catch (cause) { error.value = cause instanceof Error ? cause.message : 'Операцию выполнить не удалось.' }
  finally { busy.value = false }
}

function expire() {
  profile.value = null
  panel.value = false
  password.value = ''
  newPassword.value = ''
}
function choose(next: typeof mode.value) {
  mode.value = next
  password.value = ''
  newPassword.value = ''
  login.value = next === 'profile' ? profile.value?.login ?? '' : ''
  displayName.value = next === 'profile' ? profile.value?.displayName ?? '' : ''
  error.value = ''
  notice.value = ''
}
function signIn() {
  return perform(async () => {
    profile.value = await accountApi.login(login.value, password.value)
    password.value = ''
  })
}
function submit() {
  return perform(async () => {
    if (mode.value === 'delete') {
      await accountApi.delete(password.value)
      expire()
      return
    }
    if (mode.value === 'create') {
      const account = await accountApi.createAdministrator(login.value, displayName.value, password.value)
      login.value = ''
      displayName.value = ''
      notice.value = `Администратор ${account.login} добавлен.`
    } else {
      profile.value = await accountApi.update(login.value, displayName.value, password.value, newPassword.value || null)
      notice.value = 'Настройки аккаунта сохранены.'
    }
    password.value = ''
    newPassword.value = ''
  })
}
onMounted(async () => {
  window.addEventListener('mealplan-session-expired', expire)
  try { profile.value = (await refreshSession())?.profile ?? null }
  catch { error.value = 'Сервер недоступен. Попробуйте войти снова.' }
  finally { checking.value = false }
})
onUnmounted(() => window.removeEventListener('mealplan-session-expired', expire))
</script>

<template>
  <main v-if="checking" class="shell content" role="status">Проверка сеанса…</main>
  <main v-else-if="!profile" class="shell content account-page">
    <form class="catalog account-card" @submit.prevent="signIn">
      <h1>Вход в админку</h1>
      <label class="field">Логин<input v-model="login" required maxlength="40" autocomplete="username" /></label>
      <label class="field">Пароль<input v-model="password" required type="password" maxlength="128" autocomplete="current-password" /></label>
      <p v-if="error" class="error" role="alert">{{ error }}</p>
      <button class="primary" :disabled="busy">Войти</button>
    </form>
  </main>
  <template v-else>
    <div class="shell account-bar">
      <button class="text-button" :disabled="busy" @click="panel = !panel; choose('profile')">
        {{ panel ? 'Вернуться в каталог' : 'Аккаунт · ' + profile.displayName }}
      </button>
      <button class="text-button" :disabled="busy" @click="perform(async () => { await accountApi.logout(); expire() })">Выйти</button>
    </div>
    <p v-if="error && !panel" class="shell error" role="alert">{{ error }}</p>
    <main v-if="panel" class="shell content account-page">
      <form class="catalog account-card" @submit.prevent="submit">
        <h1>Аккаунт</h1>
        <nav class="account-actions" aria-label="Действия с аккаунтами">
          <button type="button" class="secondary" :disabled="busy" @click="choose('profile')">Настройки</button>
          <button type="button" class="secondary" :disabled="busy" @click="choose('create')">Добавить администратора</button>
          <button type="button" class="text-button danger-text" :disabled="busy" @click="choose('delete')">Удаление аккаунта</button>
        </nav>
        <template v-if="mode !== 'delete'">
          <label class="field">Логин<input v-model="login" required maxlength="40" autocomplete="username" /></label>
          <label class="field">Имя<input v-model="displayName" required maxlength="80" autocomplete="name" /></label>
        </template>
        <p v-else>Для удаления своего аккаунта подтвердите пароль.</p>
        <label class="field">{{ mode === 'create' ? 'Пароль администратора' : 'Текущий пароль' }}
          <input v-model="password" required type="password" maxlength="128"
                 :minlength="mode === 'create' ? 8 : undefined"
                 :autocomplete="mode === 'create' ? 'new-password' : 'current-password'" />
        </label>
        <label v-if="mode === 'profile'" class="field">Новый пароль
          <input v-model="newPassword" type="password" minlength="8" maxlength="128" autocomplete="new-password" />
        </label>
        <p v-if="error" class="error" role="alert">{{ error }}</p>
        <p v-if="notice" class="notice" role="status">{{ notice }}</p>
        <button :class="mode === 'delete' ? 'danger' : 'primary'" :disabled="busy">
          {{ mode === 'delete' ? 'Удалить аккаунт' : mode === 'create' ? 'Создать администратора' : 'Сохранить' }}
        </button>
      </form>
    </main>
    <App v-else />
  </template>
</template>
