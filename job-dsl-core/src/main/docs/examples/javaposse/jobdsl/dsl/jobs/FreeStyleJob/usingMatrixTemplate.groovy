freeStyleJob('test-single') {
    usingMatrixTemplate('test-matrix')
    parameters {
        stringParam('DATABASE', 'postgres')
    }
}
