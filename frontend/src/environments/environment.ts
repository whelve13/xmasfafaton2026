export const environment = {
  production: false,
  envName: 'Local (dev)',
  mockAuth: false, // Local UI dev only — set to false
  apiUrl: '/api',
  graphqlPublicUrl: '/graphql/public',
  graphqlUrl: '/graphql',
  apkDownloadUrl: 'https://github.com/LiviuTurcan/xmasfafaton2026/releases/latest/download/volunteer-app.apk',
  keycloak: {
    url: 'http://localhost:8080',
    realm: 'volunteer',
    clientId: 'volunteer-fe'
  }
};
