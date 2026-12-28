package main

import (
	"fmt"
	"os"
	"receptor.app/cli/internal/wiregen"
)

func main() {
	if err := generate(); err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(1)
	}
}

func generate() error {
	source, err := os.ReadFile("../core/src/main/kotlin/receptor/core/wire/Wire.kt")
	if err != nil {
		return err
	}
	output, err := wiregen.Generate(source)
	if err != nil {
		return err
	}
	return os.WriteFile("wire_names.go", output, 0o644)
}
