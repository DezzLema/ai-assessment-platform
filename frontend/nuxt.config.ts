export default defineNuxtConfig({
  devtools: { enabled: true },

  runtimeConfig: {
    public: {
      // Переопределяется через NUXT_PUBLIC_API_BASE при развёртывании.
      // Значение по умолчанию — только для локальной разработки.
      apiBase: process.env.NUXT_PUBLIC_API_BASE || 'http://localhost:8000',

      // Бренд фиксируется на развёртывание: ritg (по умолчанию) или vt.
      brand: process.env.NUXT_PUBLIC_BRAND || 'ritg',
    },
  },
})
