package main

import (
	"bytes"
	"os"
	"receptor.app/cli/internal/wiregen"
	"testing"
)

func TestWireNamesAreGeneratedFromKotlin(t *testing.T) {
	source, err := os.ReadFile("../core/src/main/kotlin/receptor/core/wire/Wire.kt")
	if err != nil {
		t.Fatal(err)
	}
	expected, err := wiregen.Generate(source)
	if err != nil {
		t.Fatal(err)
	}
	actual, err := os.ReadFile("wire_names.go")
	if err != nil {
		t.Fatal(err)
	}
	if !bytes.Equal(expected, actual) {
		t.Fatal("wire_names.go drifted from Kotlin Wire and Frame; run go run ./cmd/wiregen from cli")
	}
}
