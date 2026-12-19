package com.drivemate.app;

import java.util.List;

/**
 * Whether a turn is legal at a junction, from the tile's turn rules. Each rule is {to way, policy}:
 * 1 = no turn onto that way, 3 = no U-turn onto it, 2 = only this turn, 4 = only a U-turn onto it.
 * With any "only" rule present the turn must match one; a U-turn (next node == previous) needs an explicit rule.
 */
final class TurnRestrictions {
    private TurnRestrictions() {}
    static boolean allowed(long prev,long next,long way,List<long[]> rules){
        boolean only=false,matched=false,explicitU=false;
        for(long[] r:rules){long to=r[0],policy=r[1];
            if(policy==1&&to==way)return false;
            if(policy==3&&to==way&&next==prev)return false;
            if(policy==2||policy==4){only=true;if(to==way&&(policy==2||next==prev)){matched=true;if(policy==4)explicitU=true;}}
        }return (!only||matched)&&(next!=prev||explicitU);
    }
}
