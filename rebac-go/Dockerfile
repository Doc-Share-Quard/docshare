FROM golang:1.27.4-alpine AS build
WORKDIR /app
COPY go.mod go.sum ./
RUN go mod download
COPY cmd cmd
COPY internal internal
RUN go test ./... \
    && CGO_ENABLED=0 go build -o /rebac ./cmd/rebac \
    && CGO_ENABLED=0 go build -o /seed-demo ./cmd/seed-demo

FROM alpine:3.23
RUN apk add --no-cache ca-certificates curl
COPY --from=build /rebac /usr/local/bin/rebac
COPY --from=build /seed-demo /usr/local/bin/seed-demo
EXPOSE 8081
ENTRYPOINT ["/usr/local/bin/rebac"]
