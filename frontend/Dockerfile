# Etapa 1: compila o front (Vite gera a pasta dist)
FROM node:22-alpine AS build
WORKDIR /app
COPY package*.json ./
RUN npm ci
COPY . .
# Se o front lê a URL da API de uma variável do Vite, descomente as 2 linhas:
# ARG VITE_API_URL
# ENV VITE_API_URL=$VITE_API_URL
RUN npm run build

# Etapa 2: serve os arquivos prontos com Nginx (imagem final bem leve)
FROM nginx:1.27-alpine
# Aplica correções de segurança dos pacotes da imagem base
RUN apk upgrade --no-cache
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
