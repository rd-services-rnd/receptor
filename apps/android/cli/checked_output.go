package main

import "io"

type checkedOutput struct {
	target io.Writer
	err    error
}

func (o *checkedOutput) Write(data []byte) (int, error) {
	count, err := o.target.Write(data)
	if err != nil && o.err == nil {
		o.err = err
	}
	return count, err
}
