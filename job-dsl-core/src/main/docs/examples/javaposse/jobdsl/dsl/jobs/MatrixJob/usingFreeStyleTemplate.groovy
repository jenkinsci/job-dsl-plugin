matrixJob('test-matrix') {
    usingFreeStyleTemplate('test-template')
    axes {
        text('DATABASE', 'mysql', 'postgres')
    }
}
