/** @type {import('tailwindcss').Config} */
export default {
  content: ['./index.html', './src/**/*.{ts,tsx}'],
  theme: {
    extend: {
      colors: {
        nmc: {
          navy: '#1B365D',
          saffron: '#D97706',
        },
      },
    },
  },
  plugins: [],
};

