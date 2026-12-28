package main

import (
	"fmt"
	"os"
	"path/filepath"
	"strings"
)

func fileRoots() []string {
	roots := []string{wireSharedStorage, wireSharedStorageLink}
	for _, name := range []string{"HOME", "TMPDIR", "RECEPTOR_HOME"} {
		if value := os.Getenv(name); value != "" {
			roots = append(roots, value)
		}
	}
	return roots
}

func findInsideFileRoots(path, cwd string) (string, bool) {
	real, ok := resolveRealPath(path, cwd)
	if !ok {
		return "", false
	}
	for _, root := range fileRoots() {
		realRoot, ok := resolveRealPath(root, "/")
		if !ok {
			continue
		}
		rel, err := filepath.Rel(realRoot, real)
		if err == nil && rel != ".." && !strings.HasPrefix(rel, "../") {
			return real, true
		}
	}
	return "", false
}

func resolveRealPath(path, cwd string) (string, bool) {
	if !filepath.IsAbs(path) {
		path = cwd + string(filepath.Separator) + path
	}
	real := string(filepath.Separator)
	for _, element := range strings.Split(path, string(filepath.Separator)) {
		switch element {
		case "", ".":
			continue
		case "..":
			real = filepath.Dir(real)
			continue
		}
		next := filepath.Join(real, element)
		if info, err := os.Lstat(next); err == nil && info.Mode()&os.ModeSymlink != 0 {
			resolved, err := filepath.EvalSymlinks(next)
			if err != nil {
				return "", false
			}
			next = resolved
		}
		real = next
	}
	return real, true
}

func outsideFileRoots(path string) string {
	return fmt.Sprintf("%s is outside your home, your tmp folder and shared storage", path)
}

func resolve(path, cwd string) string {
	if strings.HasPrefix(path, "~/") {
		if home := os.Getenv("HOME"); home != "" {
			return filepath.Join(home, path[2:])
		}
	}
	if filepath.IsAbs(path) {
		return path
	}
	return filepath.Join(cwd, path)
}
