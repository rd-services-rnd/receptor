package main

import (
	"errors"
	"io/fs"
	"os"
	"path/filepath"
	"syscall"
)

func readPathKind(path string) string {
	if !filepath.IsAbs(path) {
		return wirePathKindMissing
	}
	info, err := os.Stat(path)
	switch {
	case err == nil && info.Mode().IsRegular():
		return wirePathKindFile
	case err == nil && info.IsDir():
		return wirePathKindFolder
	case err == nil:
		return wirePathKindOther
	case errors.Is(err, fs.ErrNotExist) || errors.Is(err, syscall.ENOTDIR):
		return wirePathKindMissing
	default:
		return wirePathKindOther
	}
}
