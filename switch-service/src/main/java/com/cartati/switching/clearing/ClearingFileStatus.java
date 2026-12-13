package com.cartati.switching.clearing;

/** GENERATING pendant le job, READY une fois le contenu écrit et annoncé, FAILED si le job échoue. */
public enum ClearingFileStatus {
    GENERATING,
    READY,
    FAILED
}
