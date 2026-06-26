.PHONY: build run bench
build:
	mkdir -p out
	javac --release 21 -Xlint:all -d out src/*.java

run: build
	java -cp out Ember

bench: build
	java -cp out Bench

.PHONY: test
test: build
	javac --release 21 -Xlint:all -cp out -d out test/*.java
	java -ea -cp out Suite
