import { defineConfig } from 'astro/config';
import starlight from '@astrojs/starlight';

export default defineConfig({
  site: 'https://tatsy.github.io',
  base: '/androshogi/',
  integrations: [
    starlight({
      title: 'AndroShogi',
      logo: { src: './src/assets/app_icon.webp' },
      locales: { root: { label: '日本語', lang: 'ja' } },
      social: [{ icon: 'github', label: 'GitHub', href: 'https://github.com/tatsy/androshogi' }],
      sidebar: [{ label: 'はじめに', slug: 'getting-started' }],
      customCss: ['./src/site.css'],
    }),
  ],
});
