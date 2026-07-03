.PHONY: build run bench
build:
	mkdir -p out
	javac --release 21 -Xlint:all -d out src/*.java

run: build
	java -cp out Ember

bench: build
	java -cp out Bench
	java -cp out Trace

.PHONY: test
test: build
	javac --release 21 -Xlint:all -cp out -d out test/*.java
	java -ea -cp out Suite
	java -ea -cp out Wire

.PHONY: stress
SECONDS_RUN ?= 60
stress: test
	java -ea -cp out Wire $(SECONDS_RUN)
