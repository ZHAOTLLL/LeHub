在你运行 mvn spring-boot:run 的那个终端里，正常关闭就是：

Ctrl + C
如果感觉没关干净，按这个顺序查和关：

ss -ltnp '( sport = :8080 )'
如果看到类似 pid=405657，用 PID 关掉：

kill 405657
还不行再强制：

kill -9 405657
也可以一行按端口关：

fuser -k 8080/tcp
Docker 依赖服务不用关的话就保持着。要关 Docker 里的 MySQL/Redis/Kafka/Zookeeper：

docker compose stop
下次再启：

docker compose up -d mysql redis zookeeper kafka