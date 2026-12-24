import eslint from '@eslint/js';
import angular from 'angular-eslint';
import tseslint from 'typescript-eslint';

export default tseslint.config(
  { ignores: ['dist', '.angular', 'src/app/api/schema.d.ts', 'playwright-report', 'test-results'] },
  {
    files: ['**/*.ts'],
    extends: [
      eslint.configs.recommended,
      ...tseslint.configs.strict,
      ...angular.configs.tsRecommended,
    ],
    processor: angular.processInlineTemplates,
    rules: {
      // The logo is a component with only a template.
      '@typescript-eslint/no-extraneous-class': ['error', { allowWithDecorator: true }],
      // Component styles become <style> tags, which our Content-Security-Policy blocks. Use src/styles/.
      'no-restricted-syntax': [
        'error',
        {
          selector:
            "Decorator[expression.callee.name='Component'] Property[key.name=/^style(s|Url|Urls)$/]",
          message: 'Put styles in src/styles/: component styles are blocked by the CSP.',
        },
      ],
    },
  },
  {
    files: ['**/*.html'],
    extends: [...angular.configs.templateRecommended, ...angular.configs.templateAccessibility],
  },
);
