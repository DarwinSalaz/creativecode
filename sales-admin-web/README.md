# Portfolio Admin Web

Consola web administrativa independiente de la aplicación móvil. Su primera entrega es de solo lectura y reúne:

- indicadores de ventas, recaudo, cartera y clientes;
- evolución mensual para periodos de 6, 12 o 24 meses;
- filtro y comparación por cartera;
- resumen de cajas activas.

El acceso usa los usuarios existentes y el backend valida que el perfil esté activo y sea administrador (`user_profile_id = 1`). El token permanece en `sessionStorage`.

## Desarrollo

```bash
npm ci --include=optional
npm start
```

La API debe estar disponible en `/api/portfolio/admin/v1`. En desarrollo puede usarse un proxy local si el backend se ejecuta en otro puerto.

## Empaquetado

```bash
cd sales-admin-web
npm ci --include=optional
npm run build

cd ..
JAVA_HOME="$PWD/.local/jdks/temurin8-x64/Contents/Home" ./gradlew test bootJar \
  -PpackageSportsWeb -PpackageSalesAdminWeb
```

El JAR sirve la consola en `/admin/` y conserva Sports en `/sports/index.html`.

## Despliegue

La consola administrativa se publica junto con el backend, por lo que no requiere un servicio de despliegue independiente.

Después de publicar el JAR, se puede verificar la consola ingresando a la ruta `/admin/` del dominio del backend.
