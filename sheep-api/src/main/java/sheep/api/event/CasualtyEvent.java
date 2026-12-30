package sheep.api.event;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Typed casualty settlement events: battle summary, destroyed army stacks and war tallies. */
public final class CasualtyEvent {
    public enum Kind {
        BATTLE_SUMMARY,
        ARMY_DESTROYED,
        WAR_TALLY
    }

    private final SettlementStage stage;
    private final Kind kind;
    private final int provinceId;
    private final String battleKey;
    private final String armyKey;
    private final int civId;
    private final int casualties;
    private final int regiments;
    private final List<Integer> attackerCivs;
    private final List<Integer> defenderCivs;
    private final int attackerCasualties;
    private final int defenderCasualties;
    private final List<String> attackerDefeatedArmies;
    private final List<String> defenderDefeatedArmies;
    private final boolean flag;
    private final String methodId;

    public CasualtyEvent(SettlementStage stage, Kind kind, int provinceId, String battleKey,
                         String armyKey, int civId, int casualties, int regiments,
                         List<Integer> attackerCivs, List<Integer> defenderCivs,
                         int attackerCasualties, int defenderCasualties,
                         List<String> attackerDefeatedArmies, List<String> defenderDefeatedArmies,
                         boolean flag, String methodId) {
        this.stage = stage == null ? SettlementStage.BEFORE : stage;
        this.kind = kind == null ? Kind.BATTLE_SUMMARY : kind;
        this.provinceId = provinceId;
        this.battleKey = battleKey == null ? "" : battleKey;
        this.armyKey = armyKey == null ? "" : armyKey;
        this.civId = civId;
        this.casualties = casualties;
        this.regiments = regiments;
        this.attackerCivs = Collections.unmodifiableList(new ArrayList<Integer>(
                attackerCivs == null ? Collections.<Integer>emptyList() : attackerCivs));
        this.defenderCivs = Collections.unmodifiableList(new ArrayList<Integer>(
                defenderCivs == null ? Collections.<Integer>emptyList() : defenderCivs));
        this.attackerCasualties = attackerCasualties;
        this.defenderCasualties = defenderCasualties;
        this.attackerDefeatedArmies = Collections.unmodifiableList(new ArrayList<String>(
                attackerDefeatedArmies == null ? Collections.<String>emptyList() : attackerDefeatedArmies));
        this.defenderDefeatedArmies = Collections.unmodifiableList(new ArrayList<String>(
                defenderDefeatedArmies == null ? Collections.<String>emptyList() : defenderDefeatedArmies));
        this.flag = flag;
        this.methodId = methodId == null ? "" : methodId;
    }

    public SettlementStage stage() { return stage; }

    public boolean isBefore() { return stage.isBefore(); }

    public boolean isAfter() { return stage.isAfter(); }

    public Kind kind() { return kind; }

    public int provinceId() { return provinceId; }

    public String battleKey() { return battleKey; }

    public String armyKey() { return armyKey; }

    public int civId() { return civId; }

    public int casualties() { return casualties; }

    public int regiments() { return regiments; }

    public List<Integer> attackerCivs() { return attackerCivs; }

    public List<Integer> defenderCivs() { return defenderCivs; }

    public int attackerCasualties() { return attackerCasualties; }

    public int defenderCasualties() { return defenderCasualties; }

    public List<String> attackerDefeatedArmies() { return attackerDefeatedArmies; }

    public List<String> defenderDefeatedArmies() { return defenderDefeatedArmies; }

    public boolean flag() { return flag; }

    public String methodId() { return methodId; }

    @Override
    public String toString() {
        return "CasualtyEvent{" + stage + ", " + kind + ", battle=" + battleKey + ", army=" + armyKey
                + ", civ=" + civId + ", casualties=" + casualties + ", attacker=" + attackerCasualties
                + ", defender=" + defenderCasualties + "}";
    }
}
