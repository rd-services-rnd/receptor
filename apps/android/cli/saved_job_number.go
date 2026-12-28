package main

import (
	"os"
	"path/filepath"
	"strings"
)

type savedNumberKind uint8

const (
	numberMissing savedNumberKind = iota
	numberUnreadable
	numberInvalid
	numberValue
)

type savedJobField string

const (
	jobStartedField savedJobField = "started"
	jobExitField    savedJobField = "exit"
	jobPIDField     savedJobField = "pid"
)

type savedJobNumber[T int | int64] struct {
	kind  savedNumberKind
	value T
}

func readSavedJobNumber[T int | int64](dir string, field savedJobField, parse func(string) (T, error), recordFailure func(string)) savedJobNumber[T] {
	raw, err := os.ReadFile(filepath.Join(dir, string(field)))
	if err != nil {
		if os.IsNotExist(err) {
			return savedJobNumber[T]{kind: numberMissing}
		}
		recordFailure("Stored job number read failed")
		return savedJobNumber[T]{kind: numberUnreadable}
	}
	value, err := parse(strings.TrimSpace(string(raw)))
	if err != nil {
		recordFailure("Invalid stored job number")
		return savedJobNumber[T]{kind: numberInvalid, value: value}
	}
	return savedJobNumber[T]{kind: numberValue, value: value}
}
