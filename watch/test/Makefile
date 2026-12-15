# Host unit tests for the pure-C watch modules. Needs gcc (Linux, WSL or macOS).
#   make -C watch/test        build and run
CC ?= gcc
CFLAGS ?= -std=c11 -O1 -Wall -Wextra -Werror -D_DEFAULT_SOURCE
SRC = test_main.c ../src/c/level_calc.c ../src/c/history.c ../src/c/press_gate.c

.PHONY: test clean
test: test_runner
	./test_runner

test_runner: $(SRC) ../src/c/level_calc.h ../src/c/history.h ../src/c/press_gate.h
	$(CC) $(CFLAGS) -o $@ $(SRC) -lm

clean:
	rm -f test_runner
