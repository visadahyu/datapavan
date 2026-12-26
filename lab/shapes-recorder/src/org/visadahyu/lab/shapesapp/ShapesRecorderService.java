package org.visadahyu.lab.shapesapp;

import org.visadahyu.lab.shapesmic.ShapesMicrophone;

/** A session of an app that also records: the sender's own service, of the kind microphone, with the microphone beside it. */
public final class ShapesRecorderService extends ShapesLabService {
    @Override ShapesLabBeside beside() {
        return new ShapesMicrophone();
    }
}
