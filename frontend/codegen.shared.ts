import type { CodegenConfig } from '@graphql-codegen/cli';

const config: CodegenConfig = {
  schema: '../backend/src/main/resources/graphql/types.graphqls',

  generates: {
    'src/app/core/graphql/types.ts': {
      plugins: ['typescript'],
    },
  },
};

export default config;
