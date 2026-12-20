package io.github.dafeiyu.noteask;
import android.service.quicksettings.*;

public final class BackgroundTileService extends TileService {
    @Override public void onStartListening(){super.onStartListening();refresh();}
    @Override public void onClick(){super.onClick();unlockAndRun(()->{
        if(BackgroundControl.enabled(this))BackgroundControl.pause(this);else BackgroundControl.start(this);refresh();
    });}
    private void refresh(){Tile tile=getQsTile();if(tile==null)return;
        tile.setLabel("阅读助手");tile.setState(BackgroundControl.enabled(this)?Tile.STATE_ACTIVE:Tile.STATE_INACTIVE);
        tile.setSubtitle(BackgroundControl.summary(this));tile.updateTile();}
}
