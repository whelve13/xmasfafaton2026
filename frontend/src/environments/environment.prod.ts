export const environment = {
  production: true,
  envName: 'Production',
  // Render backend & Keycloak service URLs
  apiUrl: 'https://cluster-backend-4fpm.onrender.com/api',
  graphqlPublicUrl: 'https://cluster-backend-4fpm.onrender.com/graphql/public',
  graphqlUrl: 'https://cluster-backend-4fpm.onrender.com/graphql',
  apkDownloadUrl: 'https://github.com/LiviuTurcan/xmasfafaton2026/releases/latest/download/volunteer-app.apk',
  keycloak: {
    url: 'https://keycloak-z129.onrender.com',
    realm: 'volunteer',
    clientId: 'volunteer-fe'
  }
};
