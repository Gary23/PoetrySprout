FROM node:20-alpine

RUN sed -i 's/dl-cdn.alpinelinux.org/mirrors.aliyun.com/g' /etc/apk/repositories && \
    apk add --no-cache openssl tzdata

ENV TZ=Asia/Shanghai

WORKDIR /app

COPY package.json ./
RUN npm install --omit=dev --registry=https://registry.npmmirror.com && \
    npm install prisma --no-save --registry=https://registry.npmmirror.com

COPY prisma ./prisma
RUN npx prisma generate

COPY src ./src

EXPOSE 3001
CMD ["sh", "-c", "npx prisma db push --skip-generate && node src/server.js"]
