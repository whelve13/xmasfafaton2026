export const environment = {
  production: false,
  envName: 'Local (dev)',
  apiUrl: '/api',
  graphqlPublicUrl: '/graphql/public',
  graphqlUrl: '/graphql',
  keycloak: {
    url: 'http://localhost:8080',
    realm: 'volunteer',
    clientId: 'volunteer-fe'
  }
};
